package com.vlad.captive;

import java.util.*;
import net.minecraft.util.Mth;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

public class CaptorEntity extends PathfinderMob {
    private static final Map<UUID, CaptorEntity> HELD = new HashMap<>();
    private static final ResourceLocation BOUND = ResourceLocation.fromNamespaceAndPath(Captive.ID, "bound");
    private static final String[] LINES = {"Тссс...", "Молчи.", "Be quiet!", "Shut up!", "Будешь мычать, заклею ещё слой", "Никто тебя не услышит", "Ни звука, или вставлю кляп потуже"};

    private String tapeSkin = "tape_gag", clothSkin = "cloth_gag", ropeSkin = "ropes", blindSkin = "blindfold_cloth";
    private int gagLevel = 1; // 1 скотч, 2 ткань, 3 обмотка
    private int soundUntil;
    private boolean fake; // только делает вид, что ушла
    static final String[] NAMES = {"Алиса", "Мила", "Ника", "Соня"};

    int variant() {
        int look = entityData.get(LOOK);
        return look >= 0 ? look : Math.floorMod(getUUID().hashCode(), NAMES.length);
    }

    private void playMumble(Player p) {
        if (tickCount < soundUntil) return;
        boolean hand = !taped && handTime < 160 || hideTime > 0 || regag > 0 || muzzle > 0;
        var sound = grabbing || clothTime > 140 ? Captive.RAG_SOUND : hand ? Captive.HAND_SOUND
            : gagLevel == 3 ? Captive.RAG_SOUND : Captive.GAG_SOUND;
        soundUntil = tickCount + (sound == Captive.HAND_SOUND ? 34 : sound == Captive.GAG_SOUND ? 54 : 66);
        level().playSound(null, p.blockPosition(), sound.get(), SoundSource.PLAYERS, 1F, 1F);
    }

    private void nextGag() { gagLevel = Math.min(3, gagLevel + 1); }

    private static final EntityDataAccessor<Boolean> SHUSH =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);

    public boolean isShushing() { return entityData.get(SHUSH); }

    private static final EntityDataAccessor<Boolean> CHECK =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);

    // плавные жесты: считаются на стороне игрока
    float coverAnim, coverAnimO, shushAnim, shushAnimO, checkAnim, checkAnimO, holdAnim, holdAnimO, showAnim, showAnimO;

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide()) return;
        coverAnimO = coverAnim;
        shushAnimO = shushAnim;
        checkAnimO = checkAnim;
        holdAnimO = holdAnim;
        showAnimO = showAnim;
        holdAnim = Mth.approach(holdAnim, entityData.get(HOLDING) ? 1F : 0F, 0.1F);
        showAnim = Mth.approach(showAnim, entityData.get(SHOWING) ? 1F : 0F, 0.08F);
        coverAnim = Mth.approach(coverAnim, isCovering() ? 1F : 0F, 0.12F);
        shushAnim = Mth.approach(shushAnim, isShushing() ? 1F : 0F, 0.09F);
        checkAnim = Mth.approach(checkAnim, entityData.get(CHECK) ? 1F : 0F, 0.12F);
    }

    private String girlEars;
    private boolean deprived, handOn, answering, sneaky;
    private int phase, phaseTime, act, lastAct, heard, hearAt, caught;

    private String[] headSkins(String blind, boolean hand) {
        var list = new ArrayList<String>();
        if (blind != null) list.add(blind);
        list.add(gagSkin());
        if (hand) list.add("hand");
        return list.toArray(new String[0]);
    }

    private void palm(ServerPlayer p) {
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, "hand" + variant(), headSkins(null, true)));
    }

    private int loud, regag;

    // что надето на ней самой
    private String girlGag, girlBlind, pending;
    private int bindTimer, untieTimer;
    private Player worker;

    private String gagSkin() { return gagLevel == 1 ? tapeSkin : gagLevel == 2 ? clothSkin : "wrap_gag"; }

    private void gag(ServerPlayer p) {
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, null, headSkins(null, false)));
    }

    private void blind(ServerPlayer p) {
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.BLIND.get(), EquipmentSlot.HEAD, handOn ? "blindhand" + variant() : "blind", headSkins(blindSkin, handOn)));
    }

    private void ropes(ServerPlayer p) {
        wear(p, EquipmentSlot.CHEST, Captive.skinned(Captive.ROPES.get(), EquipmentSlot.CHEST, null, ropeSkin));
        wear(p, EquipmentSlot.FEET, Captive.skinned(Captive.LEGS.get(), EquipmentSlot.FEET, null, ropeSkin));
    }

    private UUID captive, prey;
    private CaptorEntity helper, boss;
    private boolean duoRolled, grabbing;
    private int strength, tapeStep, duoTime, chaseTime, grabTime;
    private static final EntityDataAccessor<Boolean> HOLDING =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SHOWING =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LOOK =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.INT);
    private BlockPos lair;
    private int struggle, cooldown, speechTime, dragTime;
    private boolean lastLeft, onPost, away;
    private int lairTime, clothTime, hideCooldown, guard, muzzle, lastMumble;
    private boolean tied, gagged; // если игрок связал или заклеил её саму

    private static final EntityDataAccessor<Boolean> COVERING =
        SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);
    private boolean taped;
    private int handTime, hideTime, noise;
    private boolean hiding, atLair;
    private Vec3 flee = Vec3.ZERO;

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COVERING, false);
        builder.define(SHUSH, false);
        builder.define(CHECK, false);
        builder.define(HOLDING, false);
        builder.define(SHOWING, false);
        builder.define(LOOK, -1);
    }

    public boolean isCovering() { return entityData.get(COVERING); }

    private void cover(boolean value) { entityData.set(COVERING, value); }

    // Пока зажимает рот, стоит вплотную и никого не толкает
    @Override
    public boolean isPushable() { return !isCovering() && !entityData.get(HOLDING) && super.isPushable(); }

    @Override
    protected void doPush(net.minecraft.world.entity.Entity other) { if (!isCovering() && !entityData.get(HOLDING)) super.doPush(other); }

    @Override
    public boolean isInWall() { return !isCovering() && !entityData.get(HOLDING) && boss == null && super.isInWall(); }

    public CaptorEntity(EntityType<? extends PathfinderMob> type, Level level) { super(type, level); }

    @Override
    protected void registerGoals() { goalSelector.addGoal(0, new FloatGoal(this)); }

    static CaptorEntity holderOf(Player p) {
        CaptorEntity c = HELD.get(p.getUUID());
        return c != null && !c.isRemoved() && c.level() == p.level() ? c : null;
    }

    private void say(String text) {
        UUID target = captive != null ? captive : prey;
        speak(target != null && level().getPlayerByUUID(target) instanceof ServerPlayer p ? p : null, text);
    }

    // короткая фраза на экране, длинная в чате
    private void speak(ServerPlayer p, String text) {
        if (p != null && text.length() > 34) {
            p.displayClientMessage(Component.literal(NAMES[variant()] + ": " + text), false);
            return;
        }
        setCustomName(Component.literal(NAMES[variant()] + ": " + (gagged ? "Мммф!" : text)));
        setCustomNameVisible(true);
        speechTime = 50;
        if (p != null) {
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(text)));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
        }
    }

    void mumble(Player p) {
        p.displayClientMessage(Component.literal("Мммф! Ммм!"), true);
        if (onPost) {
            if (tickCount - lastMumble < 20) return;
            lastMumble = tickCount;
        }
        playMumble(p);
        if (onPost) { postMumble(); return; }
        if (grabbing) {
            say(random.nextBoolean() ? "Тише-тише..." : "Тссс...");
            return;
        }
        if (!taped && duo()) { // вдвоём: мычание забирает силы
            if (tapeStep == 0) {
                if (tickCount - lastMumble >= 10) {
                    lastMumble = tickCount;
                    strength -= 30;
                }
                say(random.nextBoolean() ? "Тссс!" : "Молчи, молчи.");
            }
            return;
        }
        if (atLair && gagLevel < 3 && regag == 0 && clothTime == 0 && distanceTo(p) < 3 && ++loud >= 5) {
            regag = 50;
            muzzle = 0;
            say(gagLevel == 1 ? "Так громко? Тогда кляп из ткани..." : "Всё ещё мычишь? Тогда замотаю тебе рот.");
            return;
        }
        struggle = Math.max(0, struggle - 10);
        noise++;
        say(hideTime > 0 ? "Тихо!! Тссс!" : "Молчи! Shut up!");
    }

    // Игрок применяет предмет на неё
    boolean apply(String id, Player p) {
        if (captive != null || prey != null || boss != null && boss.captive != null || bindTimer > 0 || untieTimer > 0) return false;
        switch (Gear.kind(id)) {
            case "bind" -> {
                if (!getItemBySlot(EquipmentSlot.CHEST).isEmpty()) return false;
                pending = id;
                worker = p;
                bindTimer = 100; // 5 секунд, как в моде
                say("Эй! Что ты делаешь?!");
                return true;
            }
            case "gag" -> {
                if (girlGag != null) return false;
                girlGag = id;
                gagged = true;
            }
            default -> {
                if (girlBlind != null) return false;
                girlBlind = id;
            }
        }
        dressHead();
        say("Эй! Отпусти!");
        return true;
    }

    private void dressHead() {
        String[] skins = java.util.stream.Stream.of(girlBlind, girlGag, girlEars).filter(Objects::nonNull).toArray(String[]::new);
        setItemSlot(EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, null, skins));
    }

    private boolean hasGear() {
        return !getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !getItemBySlot(EquipmentSlot.CHEST).isEmpty();
    }

    private void free() {
        tied = gagged = false;
        girlGag = girlBlind = girlEars = null;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.FEET}) {
            setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        }
        cooldown = 200;
        say("Ещё увидимся...");
    }

    // true, пока её связывают, развязывают или она связана
    private boolean occupied() {
        if (bindTimer > 0 || untieTimer > 0) {
            getNavigation().stop();
            if (worker == null || !worker.isAlive() || distanceTo(worker) > 3.5) {
                if (bindTimer > 0 && worker != null && worker.isAlive() && !worker.isCreative()) {
                    worker.getInventory().placeItemBackInInventory(
                        new net.minecraft.world.item.ItemStack(Captive.GEAR.get(pending).get()));
                }
                bindTimer = untieTimer = 0;
                say("Не вышло!");
            } else if (bindTimer > 0) {
                worker.displayClientMessage(Component.literal("Связываешь... " + (bindTimer / 20 + 1) + "с"), true);
                if (--bindTimer == 0) {
                    tied = true;
                    setItemSlot(EquipmentSlot.CHEST, Captive.skinned(Captive.ROPES.get(), EquipmentSlot.CHEST, null, pending));
                    setItemSlot(EquipmentSlot.FEET, Captive.skinned(Captive.LEGS.get(), EquipmentSlot.FEET, null, pending));
                    say("Развяжи меня!");
                }
            } else {
                worker.displayClientMessage(Component.literal("Развязываешь... " + (untieTimer / 20 + 1) + "с"), true);
                if (--untieTimer == 0) free();
            }
            return true;
        }
        // предметы сохраняются в мире, поэтому смотрим и на них
        if (tied || girlBlind != null || !getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
            getNavigation().stop();
            setPose(Pose.STANDING);
            return true;
        }
        return false;
    }

    @Override
    protected InteractionResult mobInteract(Player p, InteractionHand hand) {
        if (hasGear() && p.getItemInHand(hand).isEmpty()) {
            if (!level().isClientSide() && bindTimer == 0 && untieTimer == 0) {
                if (getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
                    free();
                } else {
                    worker = p;
                    untieTimer = 200; // 10 секунд, как в моде
                }
            }
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(p, hand);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (speechTime > 0 && --speechTime == 0) setCustomName(null);
        if (cooldown > 0) cooldown--;
        if (occupied()) return;
        if (boss != null) { followBoss(level); return; }
        if (prey != null) { chase(level); return; }
        if (captive != null) { hold(level); return; }
        setPose(Pose.STANDING);
        if (cooldown > 0) return;
        Player p = level.getNearestPlayer(this, 40);
        if (p == null || p.isCreative() || p.isSpectator() || holderOf(p) != null) return;
        if (!duoRolled) { // в половине случаев их двое
            duoRolled = true;
            if (random.nextBoolean()) callFriend(level);
        }
        Vec3 toMe = position().subtract(p.position()).normalize();
        boolean seen = p.getLookAngle().dot(toMe) > 0.3 && p.hasLineOfSight(this);
        if (!seen && distanceTo(p) < 12) { // крадётся со спины
            setPose(Pose.CROUCHING);
            Vec3 back = p.position().subtract(Vec3.directionFromRotation(0, p.getYRot()).scale(0.8));
            getNavigation().moveTo(back.x, back.y, back.z, 0.8);
        } else {
            getNavigation().moveTo(p, 1.1);
        }
        if (distanceTo(p) < 1.6 && hasLineOfSight(p)) capture(level, (ServerPlayer) p);
    }

    private void capture(ServerLevel level, ServerPlayer p) {
        captive = p.getUUID();
        HELD.put(captive, this);
        tapeSkin = Gear.random(random, "tape_gag");
        clothSkin = Gear.random(random, "cloth_gag");
        ropeSkin = Gear.random(random, "ropes");
        blindSkin = Gear.random(random, "blindfold");
        struggle = dragTime = handTime = hideTime = noise = 0;
        strength = 1000;
        tapeStep = duoTime = 0;
        taped = hiding = false;
        setPose(Pose.STANDING);
        cover(true);
        modify(p, Attributes.MOVEMENT_SPEED, true);
        modify(p, Attributes.JUMP_STRENGTH, true);
        say("Тссс... не кричи.");
        soundUntil = 0;
        playMumble(p);
    }

    private static void modify(Player p, net.minecraft.core.Holder<Attribute> attribute, boolean add) {
        AttributeInstance a = p.getAttribute(attribute);
        if (a == null) return;
        if (add) a.addOrUpdateTransientModifier(new AttributeModifier(BOUND, -0.95, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else a.removeModifier(BOUND);
    }

    private static void wear(ServerPlayer p, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        wear(p, slot, new net.minecraft.world.item.ItemStack(item));
    }

    private static void wear(ServerPlayer p, EquipmentSlot slot, net.minecraft.world.item.ItemStack stack) {
        var old = p.getItemBySlot(slot);
        if (net.minecraft.world.item.ItemStack.isSameItemSameComponents(old, stack)) return;
        if (!old.isEmpty() && !Captive.isWorn(old)) p.getInventory().placeItemBackInInventory(old.copy()); // свою броню не теряешь
        p.setItemSlot(slot, stack);
    }

    private void release() {
        if (captive == null) return;
        HELD.remove(captive);
        Player p = level().getPlayerByUUID(captive);
        if (p != null) {
            modify(p, Attributes.MOVEMENT_SPEED, false);
            modify(p, Attributes.JUMP_STRENGTH, false);
            Captive.strip(p);
        }
        captive = null;
        onPost = away = atLair = fake = false;
        gagLevel = 1;
        deprived = handOn = answering = sneaky = false;
        caught = heard = 0;
        entityData.set(SHUSH, false);
        entityData.set(CHECK, false);
        loud = regag = 0;
        hideTime = 0;
        lairTime = clothTime = muzzle = 0;
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        if (p != null) {
            p.removeEffect(MobEffects.BLINDNESS);
            p.removeEffect(MobEffects.DARKNESS);
        }
        hiding = false;
        cover(false);
        setPose(Pose.STANDING);
        grabbing = false;
        tapeStep = duoTime = 0;
        entityData.set(HOLDING, false);
        entityData.set(SHOWING, false);
        if (helper == null || helper.isRemoved()) {
            helper = null;
            duoRolled = false;
        }
        cooldown = 200; // 10 секунд на побег
    }

    private static final int ACT = 0, OUT = 1, WAIT = 2, IN = 3, CATCH = 4;
    private static final String[] TAUNTS = {
        "Можешь не стараться: здесь тебя никто и никогда не найдёт.",
        "Рот я тебе заткнула на совесть. Слышишь, как стало тихо?",
        "Если кто-то подойдёт близко, я прикрою тебе ротик ладошкой. Для надёжности.",
        "Зови сколько хочешь, дальше этого кляпа твой голос не уйдёт.",
        "Я всё продумала: домик далеко, рот заклеен, а узлы крепкие.",
        "Мычи, пока я во дворе. Всё равно я вернусь раньше, чем тебя услышат."
    };
    private static final String[] HAND_TAUNTS = {
        "Вот так: кляп, а поверх него моя ладонь. Теперь ни звука.",
        "Я всё слышала. Теперь мычи мне прямо в руку, если получится.",
        "Ладошка на месте. Подержу, пока не расхочется звать на помощь."
    };
    private int visit, taunt, actTime;

    // Двор перед дверью, чтобы ей было куда выйти
    private void startPost(ServerLevel level) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 4; dz <= 7; dz++) {
                level.setBlockAndUpdate(lair.offset(dx, -1, dz), Blocks.SPRUCE_PLANKS.defaultBlockState());
                for (int dy = 0; dy < 3; dy++) level.setBlockAndUpdate(lair.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
            }
        }
        Vec3 s = spot();
        setPos(s.x, s.y, s.z + 1.3);
        visit = 0;
        setPhase(ACT);
    }

    private void setPhase(int next) {
        phase = next;
        phaseTime = actTime = 0;
        muzzle = 0;
    }

    private boolean insideHouse() { return getZ() < lair.getZ() + 3; }

    // Идёт по прямой сама, без поиска пути: так она не застревает
    private boolean walk(double x, double z, double speed) {
        double dx = x - getX(), dz = z - getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.05) return true;
        double k = Math.min(speed, dist) / dist;
        setPos(getX() + dx * k, lair.getY(), getZ() + dz * k);
        turn((float) Math.toDegrees(Math.atan2(-dx, dz)));
        return false;
    }

    private void turn(float yaw) { setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw); }

    private void face(Vec3 s) { turn((float) Math.toDegrees(Math.atan2(getX() - s.x, s.z - getZ()))); }

    private void chat(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(NAMES[variant()] + ": " + text), false);
    }

    // Слышит только пока она в доме
    private void postMumble() {
        if (phase == CATCH) return;
        if (!insideHouse()) {
            noise += 8;
            return;
        }
        setPhase(CATCH);
        if (++caught >= 2 && gagLevel < 3) {
            caught = 0;
            nextGag();
            say(gagLevel == 2 ? "Держи кляп из ткани." : "Заматываю рот.");
        } else {
            say("Тссс! Тихо!");
        }
    }

    private void post(ServerLevel level, ServerPlayer p) {
        Vec3 s = spot();
        if (p.position().distanceToSqr(s) > 0.01) p.teleportTo(s.x, s.y, s.z);
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked = true;
        ropes(p);
        wear(p, EquipmentSlot.LEGS, Captive.skinned(Captive.POST.get(), EquipmentSlot.LEGS, null, "post"));

        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        phaseTime++;
        boolean cover = false, shush = false, check = false;
        double front = s.z + 1.3;

        if (phase == CATCH) { // подходит и закрывает рот рукой, шкала падает
            if (walk(s.x, s.z + 0.85, 0.16)) {
                face(s);
                cover = true;
                muzzle++;
                if (muzzle % 2 == 0 && noise > 0) noise--;
                if (muzzle == 25) chat(p, HAND_TAUNTS[taunt % HAND_TAUNTS.length]);
                if (muzzle >= 70) setPhase(OUT);
            }
        } else if (phase == ACT && visit % 2 == 0) { // сбоку проверяет верёвки
            if (walk(s.x + 0.85, s.z + 0.25, 0.09)) {
                face(s);
                check = true;
                actTime++;
                if (actTime == 8) say("Проверим узлы...");
                if (actTime == 15 || actTime == 40 || actTime == 65) {
                    level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.8F);
                }
                if (actTime == 45) chat(p, TAUNTS[taunt++ % TAUNTS.length]);
                if (actTime >= 90) setPhase(OUT);
            }
        } else if (phase == ACT) { // палец к губам
            if (walk(s.x, s.z + 1.15, 0.09)) {
                face(s);
                shush = true;
                actTime++;
                if (actTime == 10) say("Тссс...");
                if (actTime == 35) chat(p, TAUNTS[taunt++ % TAUNTS.length]);
                if (actTime >= 80) setPhase(OUT);
            }
        } else if (phase == OUT) { // сначала в проход, потом во дворик
            if (Math.abs(getX() - s.x) > 0.1) walk(s.x, front, 0.1);
            else if (walk(s.x, s.z + 7, 0.1)) setPhase(WAIT);
        } else if (phase == WAIT) {
            if (phaseTime >= 100) setPhase(IN);
        } else if (walk(s.x, front, 0.1)) {
            visit++;
            setPhase(ACT);
        }

        cover(cover);
        entityData.set(SHUSH, shush);
        entityData.set(CHECK, check);
        setPose(check ? Pose.CROUCHING : Pose.STANDING);
        setXRot(check ? 25 : 0);
        handOn = cover;
        blind(p);

        if (tickCount % 20 == 0 && noise > 0) noise--;
        if (noise >= 100) {
            release();
            p.displayClientMessage(Component.literal("Ты освободился! Беги!"), true);
            startChase(p);
            return;
        }
        int bars = noise / 5;
        String status = insideHouse() ? "Она в доме — тихо! " : "Она вышла — мычи (N)! ";
        p.displayClientMessage(Component.literal(status + "[" + "|".repeat(bars) + ".".repeat(20 - bars) + "]"), true);
    }

    private void standBehind(Player p) {
        Vec3 spot = p.position().subtract(Vec3.directionFromRotation(0, p.getYRot()).scale(0.45));
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        setPos(spot.x, spot.y, spot.z);
        setYRot(p.getYRot());
        setYBodyRot(p.getYRot());
        setYHeadRot(p.getYRot());
    }

    private void hold(ServerLevel level) {
        if (!(level.getPlayerByUUID(captive) instanceof ServerPlayer p) || !p.isAlive() || p.isCreative() || p.isSpectator()) {
            release();
            return;
        }
        if (tickCount % 30 == 0 && loud > 0) loud--;
        if (regag > 0) { // держит рукой и меняет кляп
            standBehind(p);
            cover(true);
            p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
            p.hurtMarked = true;
            wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand" + variant(), "hand"));
            if (--regag > 0) return;
            nextGag();
            loud = 0;
            cover(false);
            if (onPost) blind(p); else gag(p);
            say("Вот так. Сквозь ткань не докричишься.");
        }
        if (onPost) { post(level, p); return; }
        if (!taped && duo()) { duoHold(level, p); return; }
        // Вырываться: быстро нажимать A и D по очереди
        var input = p.getLastClientInput();
        if (input.left() != input.right() && input.left() != lastLeft) {
            lastLeft = input.left();
            struggle += clothTime > 140 ? 1 : gagLevel > 1 ? 2 : taped ? 3 : 5;
        }
        if (tickCount % 4 == 0 && struggle > 0) struggle--;
        if (struggle >= 100) {
            boolean early = !taped;
            boolean fromHouse = atLair;
            release();
            if (early) cooldown = 100;
            p.displayClientMessage(Component.literal("Ты вырвался! Беги!"), true);
            if (fromHouse) startChase(p);
            else say("Стой! Я всё равно заклею тебе рот!");
            return;
        }
        String bar = " [" + "|".repeat(struggle / 5) + ".".repeat(20 - struggle / 5) + "] A/D";

        if (!taped) { // этап 1: рука на рту, 8 секунд
            if (handTime < 160) wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand" + variant(), "hand")); // только ладонь
            else gag(p);
            standBehind(p);
            p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
            p.hurtMarked = true;
            handTime++;
            p.displayClientMessage(Component.literal((handTime < 160 ? "Рот зажат рукой " + (8 - handTime / 20) + "с" : "Связывает тебя...") + bar), true);
            if (handTime == 45) say("Тссс... тише, тише.");
            if (handTime == 90) say("Не замолчишь, заклею тебе рот.");
            if (handTime == 130) say("Сейчас вставлю тебе кляп...");
            if (handTime == 160) {
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F);
                say("Заклеила. А теперь свяжу.");
            }
            if (handTime >= 220) {
                taped = true;
                struggle = 0;
                cover(false);
                if (lair == null) chooseLair(level, p);
                gag(p);
                ropes(p);
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F);
                say("Всё. Теперь помолчишь.");
            }
            return;
        }
        if (hideCooldown > 0) hideCooldown--;
        if (atLair) { lairStage(level, p); return; }
        if (duo()) escort(p);
        if (hideTime == 0 && hideCooldown == 0 && tickCount % 10 == 0) {
            var people = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, getBoundingBox().inflate(12),
                e -> e.getType() == EntityType.VILLAGER || e.getType() == EntityType.IRON_GOLEM
                    || e.getType() == EntityType.WANDERING_TRADER);
            if (!people.isEmpty()) {
                Vec3 from = p.position().subtract(people.get(0).position());
                flee = new Vec3(from.x, 0, from.z).normalize();
                hideTime = 1;
                noise = 0;
                say("Тссс... замри. Там люди.");
            }
        }
        if (hideTime > 0) { hide(level, p); return; }

        gag(p);
        ropes(p);
        cover(false);
        setPose(Pose.STANDING);
        p.displayClientMessage(Component.literal("Связан и заклеен" + bar), true);

        // Рядом с логовом (или если долго идём) оба телепортируются внутрь
        double dx = lair.getX() + 0.5 - getX(), dz = lair.getZ() + 0.5 - getZ();
        if (dx * dx + dz * dz < 144 || ++dragTime > 300) { enterLair(level, p); return; }
        if (tickCount % 10 == 0) getNavigation().moveTo(lair.getX() + 0.5, lair.getY(), lair.getZ() + 0.5, 0.8);

        Vec3 pull = position().subtract(p.position());
        double dist = pull.length();
        if (dist > 8) {
            p.teleportTo(getX(), getY(), getZ());
        } else if (dist > 2.5) {
            Vec3 v = pull.normalize().scale(0.3);
            p.setDeltaMovement(v.x, pull.y > 0.5 ? 0.42 : p.getDeltaMovement().y, v.z);
            p.hurtMarked = true;
        }
        if (tickCount % 2 == 0) { // верёвка
            for (int i = 1; i < 8; i++) {
                Vec3 point = p.position().add(pull.scale(i / 8.0));
                level.sendParticles(new DustParticleOptions(0x8B5A2B, 0.6F), point.x, point.y + 1.0, point.z, 1, 0, 0, 0, 0);
            }
        }
        if (tickCount % 70 == 0) say(LINES[random.nextInt(LINES.length)]);
    }

    // Прятки: 8 секунд стоит с ладонью на рту, потом уводит от людей
    private void hide(ServerLevel level, ServerPlayer p) {
        hideTime++;
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand" + variant(), "hand")); // вместо ленты ладонь
        ropes(p);
        cover(true);
        standBehind(p);
        setPose(hideTime <= 160 ? Pose.CROUCHING : Pose.STANDING);
        double vy = p.getDeltaMovement().y;
        if (hideTime <= 160) {
            p.setDeltaMovement(0, vy, 0);
        } else {
            BlockPos ahead = BlockPos.containing(p.position().add(flee.scale(0.7)));
            if (p.onGround() && !level.getBlockState(ahead).getCollisionShape(level, ahead).isEmpty()) vy = 0.42;
            p.setDeltaMovement(flee.x * 0.12, vy, flee.z * 0.12);
        }
        p.hurtMarked = true;
        if (hideTime == 50) say("Моя ладонь держит крепче любой ленты.");
        if (hideTime == 110) say("Дыши носом. Медленно... вот так.");
        if (hideTime == 165) say("А теперь пятимся. Шаг за шагом, и ни звука.");
        if (hideTime == 225) say("Они тебя не услышали. Как жаль, правда?");
        p.displayClientMessage(Component.literal("Зови на помощь (N): " + noise + "/8"), true);
        if (noise >= 8) {
            p.displayClientMessage(Component.literal("Тебя услышали! Она сбежала."), true);
            discard();
            return;
        }
        if (hideTime >= 260) {
            hideCooldown = 600;
            enterLair(level, p);
            say("Ушли. Ладонь устала, а лента нет.");
        }
    }

    // ---------- вторая девушка ----------

    private void callFriend(ServerLevel level) {
        CaptorEntity friend = Captive.CAPTOR.get().create(level, EntitySpawnReason.EVENT);
        if (friend == null) return;
        friend.boss = this;
        friend.duoRolled = true;
        friend.entityData.set(LOOK, (variant() + 1 + random.nextInt(NAMES.length - 1)) % NAMES.length);
        friend.setPos(getX() + 1, getY(), getZ());
        level.addFreshEntity(friend);
        helper = friend;
    }

    private boolean duo() {
        return helper != null && !helper.isRemoved() && !helper.tied && helper.bindTimer == 0
            && helper.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
    }

    @Override
    public boolean shouldBeSaved() { return boss == null && super.shouldBeSaved(); }

    // подруга ходит за первой, пока та никого не держит
    private void followBoss(ServerLevel level) {
        if (boss.isRemoved() || !boss.isAlive() || boss.level() != level) {
            discard();
            return;
        }
        if (boss.captive != null) return; // ей управляет первая
        cover(false);
        entityData.set(HOLDING, false);
        entityData.set(SHUSH, false);
        entityData.set(CHECK, false);
        setPose(Pose.STANDING);
        if (distanceTo(boss) > 16) setPos(boss.getX(), boss.getY(), boss.getZ());
        else if (tickCount % 10 == 0 && distanceTo(boss) > 2) getNavigation().moveTo(boss, 1.2);
    }

    private static void stay(CaptorEntity girl, Player p, Vec3 dir, double dist, float yaw) {
        girl.getNavigation().stop();
        girl.setDeltaMovement(Vec3.ZERO);
        girl.setPos(p.getX() + dir.x * dist, p.getY(), p.getZ() + dir.z * dist);
        girl.turn(yaw);
    }

    // одна держит ладонь, вторая руки; потом скотч и верёвки
    private void duoHold(ServerLevel level, ServerPlayer p) {
        CaptorEntity friend = helper;
        Vec3 dir = Vec3.directionFromRotation(0, p.getYRot());
        stay(this, p, dir, 0.8, p.getYRot() + 180);
        stay(friend, p, dir, -0.5, p.getYRot());
        setPose(Pose.STANDING);
        friend.setPose(Pose.STANDING);
        p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
        p.hurtMarked = true;
        duoTime++;

        if (tapeStep == 0) {
            wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "front", "hand"));
            wear(p, EquipmentSlot.CHEST, Captive.skinned(Captive.ROPES.get(), EquipmentSlot.CHEST, null)); // руки за спиной
            cover(true);
            friend.entityData.set(HOLDING, true);
            var input = p.getLastClientInput();
            if (input.left() != input.right() && input.left() != lastLeft) {
                lastLeft = input.left();
                strength -= 25;
            }
            strength -= 3;
            if (duoTime == 10) friend.speak(p, "Держу ему руки!");
            if (duoTime == 50) say("Тссс... молчи.");
            if (duoTime == 100) friend.speak(p, "Не дёргайся, силёнок не хватит.");
            if (duoTime == 150) say("Хи-хи... какой тихий.");
            if (duoTime == 210) friend.speak(p, "Чувствую, как ты слабеешь.");
            if (duoTime == 270) say("Обмякай, обмякай. Тише-тише.");
            int bars = Math.max(0, strength) / 50;
            p.displayClientMessage(Component.literal("Силы тают [" + "|".repeat(bars) + ".".repeat(20 - bars) + "] A/D, N"), true);
            if (strength <= 0) tapeStep = 1;
            return;
        }

        int t = tapeStep++;
        if (t == 1) { // показывает скотч
            cover(false);
            entityData.set(SHOWING, true);
            setItemSlot(EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(Captive.GEAR.get(tapeSkin).get()));
            if (Captive.isWorn(p.getItemBySlot(EquipmentSlot.HEAD))) p.setItemSlot(EquipmentSlot.HEAD, net.minecraft.world.item.ItemStack.EMPTY);
            p.displayClientMessage(Component.literal("Ты обмяк..."), true);
            say("Смотри, что у меня для тебя есть...");
        }
        if (t == 35) friend.speak(p, "Держу крепко. Заклеивай.");
        if (t == 60) { // клеит и разглаживает ладонью
            entityData.set(SHOWING, false);
            setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
            cover(true);
            handTime = 160;
            level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.6F);
            soundUntil = 0;
            playMumble(p);
            say("Вот так. Гладенько.");
        }
        if (t >= 60 && t < 95) wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, "front", headSkins(null, false)));
        if (t >= 95) gag(p);
        if (t == 95) { // вторая вяжет
            cover(false);
            friend.entityData.set(CHECK, true);
            say("А теперь вяжи.");
        }
        if (t >= 95) friend.setPose(Pose.CROUCHING);
        if (t == 105 || t == 130 || t == 155) {
            level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.8F);
        }
        if (t == 125) friend.speak(p, "Вяжу... не шевелись.");
        if (t >= 170) {
            taped = true;
            struggle = dragTime = 0;
            friend.entityData.set(CHECK, false);
            friend.entityData.set(HOLDING, false);
            friend.setPose(Pose.STANDING);
            if (lair == null) chooseLair(level, p);
            ropes(p);
            friend.speak(p, "Готово, связала. Пошли домой.");
        }
    }

    // вторая идёт рядом и дразнит
    private void escort(ServerPlayer p) {
        CaptorEntity friend = helper;
        friend.entityData.set(HOLDING, false);
        friend.entityData.set(CHECK, false);
        Vec3 ahead = new Vec3(getX() - p.getX(), 0, getZ() - p.getZ()).normalize();
        double x = p.getX() - ahead.z * 1.2, z = p.getZ() + ahead.x * 1.2;
        if (friend.distanceToSqr(x, p.getY(), z) > 36) friend.setPos(x, p.getY(), z);
        else if (tickCount % 5 == 0) friend.getNavigation().moveTo(x, p.getY(), z, 1.2);
        int beat = tickCount % 270;
        friend.entityData.set(SHUSH, beat >= 180 && beat < 220);
        if (beat == 10) friend.speak(p, "Ну как тебе кляп? Не жмёт?");
        if (beat == 95) friend.speak(p, "Не переживай: дома я проверю, крепко ли заклеен твой ротик.");
        if (beat == 180) friend.speak(p, "Тише-тише, ротик закрыт.");
        if (beat == 250) friend.speak(p, "Какой слабенький, даже пикнуть не смог.");
    }

    // ---------- погоня с тряпкой ----------

    private static final ResourceLocation CHASE = ResourceLocation.fromNamespaceAndPath(Captive.ID, "chase");

    private void startChase(ServerPlayer p) {
        prey = p.getUUID();
        chaseTime = 0;
        grabbing = false;
        cooldown = 0;
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.addOrUpdateTransientModifier(
            new AttributeModifier(CHASE, 0.45, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        say("Куда это ты собрался?");
    }

    private void stopChase() {
        release();
        prey = null;
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(CHASE);
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        cooldown = 600;
    }

    private void chase(ServerLevel level) {
        if (!(level.getPlayerByUUID(prey) instanceof ServerPlayer p) || !p.isAlive() || p.isCreative() || p.isSpectator()) {
            stopChase();
            return;
        }
        if (grabbing) { grab(level, p); return; }
        chaseTime++;
        setPose(Pose.STANDING);
        if (chaseTime == 2) setItemSlot(EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(Captive.CLOTH.get()));
        getLookControl().setLookAt(p);
        if (chaseTime < 110) { // фора около 5 секунд
            getNavigation().stop();
            p.displayClientMessage(Component.literal("Беги! Она бросится за тобой через " + ((110 - chaseTime) / 20 + 1) + "с"), true);
            return;
        }
        if (tickCount % 5 == 0) getNavigation().moveTo(p, 1.2);
        if (distanceTo(p) > 35 || chaseTime % 300 == 0 && distanceTo(p) > 8) { // отстала или застряла
            Vec3 back = p.position().subtract(Vec3.directionFromRotation(0, p.getYRot()).scale(10));
            randomTeleport(back.x, p.getY() + 1, back.z, false);
        }
        if (chaseTime % 80 == 60) say(random.nextBoolean() ? "Стой! Тряпочка ждёт тебя." : "Тссс... я уже рядом.");
        if (holderOf(p) == null && distanceTo(p) < 1.8 && hasLineOfSight(p)) {
            grabbing = true;
            grabTime = 0;
            captive = p.getUUID();
            HELD.put(captive, this);
            struggle = 0;
            modify(p, Attributes.MOVEMENT_SPEED, true);
            modify(p, Attributes.JUMP_STRENGTH, true);
            getNavigation().stop();
            soundUntil = 0;
            playMumble(p);
        }
    }

    // тряпка у лица, тихонько тащит назад
    private void grab(ServerLevel level, ServerPlayer p) {
        int t = ++grabTime;
        standBehind(p);
        cover(true);
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.CLOTH_WORN.get(), EquipmentSlot.HEAD, "cloth", "cloth"));
        var input = p.getLastClientInput();
        if (input.left() != input.right() && input.left() != lastLeft) {
            lastLeft = input.left();
            struggle += t > 300 ? 1 : 2; // под конец сил меньше
        }
        if (tickCount % 4 == 0 && struggle > 0) struggle--;
        if (struggle >= 100) {
            p.displayClientMessage(Component.literal("Ты вырвался и убежал! Она отстала."), true);
            p.displayClientMessage(Component.literal(NAMES[variant()] + ": Ладно, беги... но мы ещё увидимся."), false);
            stopChase();
            discard();
            return;
        }
        Vec3 home = new Vec3(lair.getX() + 0.5 - p.getX(), 0, lair.getZ() + 0.5 - p.getZ());
        double vy = p.getDeltaMovement().y;
        Vec3 step = home.lengthSqr() > 1 ? home.normalize().scale(0.06) : Vec3.ZERO;
        BlockPos front = BlockPos.containing(p.position().add(step.scale(12)));
        if (p.onGround() && !level.getBlockState(front).getCollisionShape(level, front).isEmpty()) vy = 0.42;
        p.setDeltaMovement(step.x, vy, step.z);
        p.hurtMarked = true;

        if (t == 5) say("Тише-тише, закрой ротик и засыпай.");
        if (t == 70) say("Тссс...");
        if (t == 130) say("Тихо мычи в тряпочку, спокойной ночи.");
        if (t == 200) say("Nighty night...");
        if (t == 270) say("Nice long nap, good boy.");
        if (t == 350) say("Спокойной ночи...");
        if (t == 190) p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 320, 0, false, false));
        if (t == 340) p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 120, 0, false, false));
        if (t % 80 == 30) { soundUntil = 0; playMumble(p); }
        if (t > 190 && t % 30 == 0) level.playSound(null, p.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 0.8F, 0.8F);
        int bar = struggle / 5;
        p.displayClientMessage(Component.literal("Вырывайся! A/D [" + "|".repeat(bar) + ".".repeat(20 - bar) + "]"), true);

        if (t >= 420) { // темнота, и он снова у столба
            grabbing = false;
            prey = null;
            AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(CHASE);
            wakeAtPost(level, p);
        }
    }

    // пока догоняет, её не остановить ударом
    @Override
    public boolean hurtServer(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, float amount) {
        return prey == null && super.hurtServer(level, source, amount);
    }

    private Vec3 spot() { return new Vec3(lair.getX() + 0.5, lair.getY(), lair.getZ() - 0.5); }

    private void enterLair(ServerLevel level, ServerPlayer p) {
        if (helper != null) { // в убежище остаётся одна, случайная
            if (duo() && random.nextBoolean()) entityData.set(LOOK, helper.variant());
            helper.discard();
            helper = null;
        }
        atLair = true;
        lairTime = hideTime = 0;
        getNavigation().stop();
        cover(false);
        setPose(Pose.STANDING);
        p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 30, 0, false, false));
        Vec3 s = spot();
        p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true);
        placeAt(s, 0, 1.6);
        gag(p);
        ropes(p);
        say("Вот мы и дома.");
    }

    // Ставит её вокруг точки: angle 0 — перед игроком, PI — за спиной
    private void placeAt(Vec3 center, double angle, double radius) {
        setPos(center.x + Math.sin(angle) * radius, center.y, center.z + Math.cos(angle) * radius);
        float yaw = (float) Math.toDegrees(Math.atan2(Math.sin(angle), -Math.cos(angle)));
        setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw);
    }

    private void lairStage(ServerLevel level, ServerPlayer p) {
        Vec3 s = spot();
        if (p.position().distanceToSqr(s) > 0.16) p.teleportTo(s.x, s.y, s.z);
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked = true;
        getNavigation().stop();
        ropes(p);
        if (clothTime > 0 || ++lairTime > 400) { sleepCloth(level, p, s); return; }
        cover(false);
        gag(p);
        placeAt(s, 0, 1.6);
        if (tickCount % 90 == 0) say(LINES[random.nextInt(LINES.length)]);
        p.displayClientMessage(Component.literal("Вырывайся: A/D [" + "|".repeat(struggle / 5) + ".".repeat(20 - struggle / 5) + "]"), true);
    }

    // Усыпление, около 19 секунд
    private void sleepCloth(ServerLevel level, ServerPlayer p, Vec3 s) {
        int t = ++clothTime;
        if (t == 1) {
            cover(false);
            gag(p);
            setItemSlot(EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(Captive.CLOTH.get()));
            p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true);
            say("Кажется, кому-то пора спать...");
        }
        if (t <= 80) { // показывает тряпку и медленно подходит
            placeAt(s, 0, 1.6 - 0.6 * t / 80.0);
            if (t == 60) say("Тихо, тихо... смотри, что у меня есть.");
        } else if (t <= 140) { // обходит со спины
            placeAt(s, Math.PI * (t - 80) / 60.0, 1.0 - 0.5 * (t - 80) / 60.0);
            if (t % 12 == 0) level.playSound(null, p.blockPosition(), SoundEvents.WOOD_STEP, SoundSource.HOSTILE, 0.6F, 0.8F);
            if (t == 100) say("Не крутись. Тихо... тихо...");
        } else { // тряпка у лица
            cover(true);
            standBehind(p);
            wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.CLOTH_WORN.get(), EquipmentSlot.HEAD, "cloth", "cloth"));
            if (t == 141) {
                level.playSound(null, p.blockPosition(), SoundEvents.WOOL_PLACE, SoundSource.HOSTILE, 1F, 0.7F);
                say("Тссс. Вот так.");
            }
            if (t == 185) {
                p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 300, 0, false, false));
                say("Дыши спокойно... хороший мальчик.");
            }
            if (t == 235) say("Тихо, тихо... глазки закрываются.");
            if (t == 285) {
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 120, 0, false, false));
                say("Nighty night...");
            }
            if (t == 335) say("Спокойной ночи, хороший мальчик.");
            if (t > 185 && t % 30 == 0) level.playSound(null, p.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 0.8F, 0.8F);
        }
        if (t == 150 || t == 220 || t == 290) { soundUntil = 0; playMumble(p); }
        int sleep = Math.min(20, Math.max(0, t - 140) / 12);
        p.displayClientMessage(Component.literal("Глаза слипаются [" + "|".repeat(sleep) + ".".repeat(20 - sleep) + "]"), true);
        if (t < 390) return;
        wakeAtPost(level, p);
    }

    private void wakeAtPost(ServerLevel level, ServerPlayer p) {
        Vec3 s = spot();
        taped = atLair = true;
        onPost = true;
        away = false;
        guard = 100;
        noise = muzzle = clothTime = 0;
        startPost(level);
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        cover(false);
        p.removeEffect(MobEffects.BLINDNESS);
        p.removeEffect(MobEffects.DARKNESS);
        p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true); // спиной к столбу
        blind(p);
        say("Выспался? Теперь сиди тихо.");
    }

    // Если рядом уже есть домик, ведёт в него, иначе строит новый и запоминает
    private void chooseLair(ServerLevel level, ServerPlayer p) {
        var data = p.getPersistentData();
        var kept = data.getCompoundOrEmpty("PlayerPersisted"); // не теряется после смерти
        String key = "captive_lair_" + level.dimension().location();
        long saved = kept.getLongOr(key, Long.MIN_VALUE);
        if (saved != Long.MIN_VALUE) {
            BlockPos old = BlockPos.of(saved);
            double dx = old.getX() - p.getX(), dz = old.getZ() - p.getZ();
            if (dx * dx + dz * dz < 150 * 150) {
                level.getChunk(old.getX() >> 4, old.getZ() >> 4);
                if (level.getBlockState(old.offset(2, 0, -2)).is(Blocks.LANTERN)
                        || level.getBlockState(old.offset(-2, 0, -2)).is(Blocks.HAY_BLOCK)) {
                    lair = old;
                    return;
                }
            }
        }
        buildLair(level);
        kept.putLong(key, lair.asLong());
        data.put("PlayerPersisted", kept);
    }

    // Маленький домик-логово примерно в 35 блоках
    private void buildLair(ServerLevel level) {
        double angle = random.nextDouble() * Math.PI * 2;
        int x = (int) (getX() + Math.cos(angle) * 35);
        int z = (int) (getZ() + Math.sin(angle) * 35);
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        lair = new BlockPos(x, y, z);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlockAndUpdate(lair.offset(dx, -1, dz), Blocks.SPRUCE_PLANKS.defaultBlockState());
                level.setBlockAndUpdate(lair.offset(dx, 3, dz), Blocks.DARK_OAK_PLANKS.defaultBlockState());
                boolean wall = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                for (int dy = 0; dy < 3; dy++) {
                    boolean door = dz == 3 && dx == 0 && dy < 2;
                    var block = wall && !door ? Blocks.SPRUCE_LOG : Blocks.AIR;
                    level.setBlockAndUpdate(lair.offset(dx, dy, dz), block.defaultBlockState());
                }
            }
        }
        level.setBlockAndUpdate(lair.offset(2, 0, -2), Blocks.LANTERN.defaultBlockState());
        level.setBlockAndUpdate(lair.offset(-2, 0, -2), Blocks.HAY_BLOCK.defaultBlockState());
    }

    @Override
    public void remove(RemovalReason reason) {
        release();
        super.remove(reason);
    }
}
