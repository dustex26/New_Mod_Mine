package com.vlad.captive;

import java.util.*;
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

    int variant() { return Math.floorMod(getUUID().hashCode(), NAMES.length); }

    private void playMumble(Player p) {
        if (tickCount < soundUntil) return;
        boolean hand = !taped && handTime < 160 || hideTime > 0 || regag > 0 || muzzle > 0;
        var sound = clothTime > 140 ? Captive.RAG_SOUND : hand ? Captive.HAND_SOUND
            : gagLevel == 3 ? Captive.RAG_SOUND : Captive.GAG_SOUND;
        soundUntil = tickCount + (sound == Captive.HAND_SOUND ? 34 : sound == Captive.GAG_SOUND ? 54 : 66);
        level().playSound(null, p.blockPosition(), sound.get(), SoundSource.PLAYERS, 1F, 1F);
    }

    private void nextGag() { gagLevel = Math.min(3, gagLevel + 1); }

    // ладонь поверх кляпа
    private void palm(ServerPlayer p) {
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, "hand", gagSkin(), "hand"));
    }
    private int loud, regag;

    // что надето на ней самой
    private String girlGag, girlBlind, pending;
    private int bindTimer, untieTimer;
    private Player worker;

    private String gagSkin() { return gagLevel == 1 ? tapeSkin : gagLevel == 2 ? clothSkin : "wrap_gag"; }

    private void gag(ServerPlayer p) {
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, null, gagSkin()));
    }

    private void blind(ServerPlayer p) {
        String[] skins = muzzle > 0 ? new String[]{blindSkin, gagSkin(), "hand"} : new String[]{blindSkin, gagSkin()};
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.BLIND.get(), EquipmentSlot.HEAD, "blind", skins));
    }

    private void ropes(ServerPlayer p) {
        wear(p, EquipmentSlot.CHEST, Captive.skinned(Captive.ROPES.get(), EquipmentSlot.CHEST, null, ropeSkin));
        wear(p, EquipmentSlot.FEET, Captive.skinned(Captive.LEGS.get(), EquipmentSlot.FEET, null, ropeSkin));
    }

    private UUID captive;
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
    }

    public boolean isCovering() { return entityData.get(COVERING); }

    private void cover(boolean value) { entityData.set(COVERING, value); }

    // Пока зажимает рот, стоит вплотную и никого не толкает
    @Override
    public boolean isPushable() { return !isCovering() && super.isPushable(); }

    @Override
    protected void doPush(net.minecraft.world.entity.Entity other) { if (!isCovering()) super.doPush(other); }

    @Override
    public boolean isInWall() { return !isCovering() && super.isInWall(); }

    public CaptorEntity(EntityType<? extends PathfinderMob> type, Level level) { super(type, level); }

    @Override
    protected void registerGoals() { goalSelector.addGoal(0, new FloatGoal(this)); }

    static CaptorEntity holderOf(Player p) {
        CaptorEntity c = HELD.get(p.getUUID());
        return c != null && !c.isRemoved() && c.level() == p.level() ? c : null;
    }

    private void say(String text) {
        setCustomName(Component.literal(NAMES[variant()] + ": " + (gagged ? "Мммф!" : text)));
        setCustomNameVisible(true);
        speechTime = 50;
        if (captive != null && level().getPlayerByUUID(captive) instanceof ServerPlayer p) {
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(NAMES[variant()] + ": " + text)));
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
        if (onPost && away && fake) { // ловушка: она никуда не уходила
            fake = away = false;
            guard = 100;
            muzzle = 50;
            noise = Math.max(0, noise - 30);
            nextGag();
            say("А я всё это время стояла рядом! Кляп понадёжнее.");
            return;
        }
        if (atLair && gagLevel < 3 && regag == 0 && clothTime == 0 && !away && distanceTo(p) < 3
                && (loud += onPost ? 2 : 1) >= 5) {
            regag = 50;
            muzzle = 0;
            say(gagLevel == 1 ? "Так громко? Тогда кляп из ткани..." : "Всё ещё мычишь? Тогда замотаю тебе рот.");
            return;
        }
        if (onPost) {
            if (!away && distanceTo(p) < 2.5) { // рядом: зажимает рот и не даёт мычать
                muzzle = 40; away = false; guard = 100;
                noise = Math.max(0, noise - 15);
                say("Даже не думай! Тссс!");
            } else {
                noise += 10;
                if (random.nextInt(10) == 0) { away = false; guard = 100; say("Я всё слышу! Тихо там!"); }
            }
            return;
        }
        struggle = Math.max(0, struggle - 10);
        noise++;
        say(hideTime > 0 ? "Тихо!! Тссс!" : "Молчи! Shut up!");
    }

    // Игрок применяет предмет на неё
    boolean apply(String id, Player p) {
        if (captive != null || bindTimer > 0 || untieTimer > 0) return false;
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
        String[] skins = java.util.stream.Stream.of(girlBlind, girlGag).filter(Objects::nonNull).toArray(String[]::new);
        setItemSlot(EquipmentSlot.HEAD, Captive.skinned(Captive.GAG.get(), EquipmentSlot.HEAD, null, skins));
    }

    private boolean hasGear() {
        return !getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !getItemBySlot(EquipmentSlot.CHEST).isEmpty();
    }

    private void free() {
        tied = gagged = false;
        girlGag = girlBlind = null;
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
        if (captive != null) { hold(level); return; }
        setPose(Pose.STANDING);
        if (cooldown > 0) return;
        Player p = level.getNearestPlayer(this, 40);
        if (p == null || p.isCreative() || p.isSpectator() || holderOf(p) != null) return;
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
        cooldown = 200; // 10 секунд на побег
    }

    // издевательства у столба
    private void tease(ServerLevel level, ServerPlayer p) {
        switch (random.nextInt(5)) {
            case 0 -> { muzzle = 50; say("Проверим кляп... прижму ладошкой. Молчи."); }
            case 1 -> {
                noise = Math.max(0, noise - 20);
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.8F);
                say("Узлы крепкие? Затяну-ка ещё разок.");
            }
            case 2 -> { muzzle = 50; say("Ещё пикнешь, и тряпка окажется поглубже."); }
            case 3 -> { soundUntil = 0; playMumble(p); say("Мммф-мммф? Что-что? Не расслышала."); }
            default -> { muzzle = 30; say("Вот так. Тихий пленник мне нравится больше."); }
        }
    }

    private void post(ServerLevel level, ServerPlayer p) {
        Vec3 spot = new Vec3(lair.getX() + 0.5, lair.getY(), lair.getZ() - 0.5);
        if (p.position().distanceToSqr(spot) > 0.01) p.teleportTo(spot.x, spot.y, spot.z);
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked = true;
        blind(p);
        ropes(p);
        wear(p, EquipmentSlot.LEGS, Captive.skinned(Captive.POST.get(), EquipmentSlot.LEGS, null, "post"));

        if (--guard <= 0) { // то уходит, то возвращается
            away = !away;
            fake = away && random.nextInt(4) == 0;
            guard = away ? 160 + random.nextInt(120) : 100;
            p.displayClientMessage(Component.literal(away ? "*шаги удаляются...*" : "*шаги приближаются...*"), false);
            level.playSound(null, p.blockPosition(), SoundEvents.WOOD_STEP, SoundSource.HOSTILE, 1F, 0.8F);
        }
        if (muzzle > 0) {
            muzzle--;
            getNavigation().stop();
            setPos(spot.x, spot.y, spot.z + 0.85);
            setYRot(180); setYBodyRot(180); setYHeadRot(180);
        } else if (tickCount % 10 == 0) {
            getNavigation().moveTo(spot.x + (fake ? 1.3 : 0), spot.y, spot.z + (fake ? 0 : away ? 8 : 1.3), 0.8);
        }
        if (!away && muzzle == 0 && guard == 60) tease(level, p);
        cover(muzzle > 0);

        if (tickCount % 20 == 0 && noise > 0) noise--;
        int bars = Math.min(20, noise / 5);
        p.displayClientMessage(Component.literal("N — мычать. Услышат: [" + "|".repeat(bars) + ".".repeat(20 - bars) + "]"), true);
        if (noise >= 100) {
            release();
            p.displayClientMessage(Component.literal("Тебя услышали и освободили! Она сбежала."), false);
            discard();
        }
    }

    // Встаёт за спиной и держит ладонь у рта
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
            wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand", "hand"));
            if (--regag > 0) return;
            nextGag();
            loud = 0;
            cover(false);
            if (onPost) blind(p); else gag(p);
            say("Вот так. Сквозь ткань не докричишься.");
        }
        if (onPost) { post(level, p); return; }
        // Вырываться: быстро нажимать A и D по очереди
        var input = p.getLastClientInput();
        if (input.left() != input.right() && input.left() != lastLeft) {
            lastLeft = input.left();
            struggle += clothTime > 140 ? 1 : gagLevel > 1 ? 2 : taped ? 3 : 5;
        }
        if (tickCount % 4 == 0 && struggle > 0) struggle--;
        if (struggle >= 100) {
            boolean early = !taped;
            release();
            if (early) cooldown = 100;
            p.displayClientMessage(Component.literal("Ты вырвался! Беги!"), true);
            say("Стой! Я всё равно заклею тебе рот!");
            return;
        }
        String bar = " [" + "|".repeat(struggle / 5) + ".".repeat(20 - struggle / 5) + "] A/D";

        if (!taped) { // этап 1: рука на рту, 8 секунд
            if (handTime < 160) wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand", "hand")); // только ладонь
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
                if (lair == null) buildLair(level);
                gag(p);
                ropes(p);
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F);
                say("Всё. Теперь помолчишь.");
            }
            return;
        }
        if (hideCooldown > 0) hideCooldown--;
        if (atLair) { lairStage(level, p); return; }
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
        wear(p, EquipmentSlot.HEAD, Captive.skinned(Captive.HAND.get(), EquipmentSlot.HEAD, "hand", "hand")); // вместо ленты ладонь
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
            p.displayClientMessage(Component.literal("Тебя услышали! Она сбежала."), false);
            discard();
            return;
        }
        if (hideTime >= 260) {
            hideCooldown = 600;
            enterLair(level, p);
            say("Ушли. Ладонь устала, а лента нет.");
        }
    }

    private Vec3 spot() { return new Vec3(lair.getX() + 0.5, lair.getY(), lair.getZ() - 0.5); }

    private void enterLair(ServerLevel level, ServerPlayer p) {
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
        int check = tickCount % 200;
        cover(check < 50);
        if (check < 50) {
            palm(p);
            placeAt(s, 0, 0.85);
            if (check == 1) say(random.nextBoolean() ? "Проверим кляп... держится. Тссс." : "Дай-ка прижму покрепче. Ни звука.");
        } else {
            gag(p);
            placeAt(s, 0, 1.6);
        }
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

        // Проснулся у столба
        onPost = true;
        away = false;
        guard = 100;
        noise = muzzle = clothTime = 0;
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        cover(false);
        p.removeEffect(MobEffects.BLINDNESS);
        p.removeEffect(MobEffects.DARKNESS);
        p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true); // спиной к столбу
        blind(p);
        say("Выспался? Теперь сиди тихо.");
        p.displayClientMessage(Component.literal("Ты очнулся у столба с завязанными глазами. Мычи (N), когда она уходит!"), false);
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
