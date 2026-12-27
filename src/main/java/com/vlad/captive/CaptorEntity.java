package com.vlad.captive;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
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
import net.minecraft.util.Mth;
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
    private static final String[] THREATS = {"Затолкаю кляп поглубже.", "Заклею рот надёжнее.", "Ещё слой — и ни звука.", "Будешь мычать — замотаю всю голову.", "Тише. Или лента будет плотнее.", "Мммф? Сейчас сделаем потуже.", "Не кричи. Никто не услышит."};
    private static final String[] CLOTH_THREATS = {"Заткну тебя тряпкой. Она надёжнее.", "Скотч не держит? Заткну тряпкой.", "Тряпка глубже. Теперь ни звука.", "Мммф? Тряпка заткнёт тебя надёжнее.", "Заклею рот тряпкой. Помолчишь."};

    public static final String[] NAMES = {"Мила", "Соня", "Ника", "Алиса"};
    private static final ChatFormatting[] COLORS = {ChatFormatting.LIGHT_PURPLE, ChatFormatting.WHITE, ChatFormatting.AQUA, ChatFormatting.DARK_PURPLE};

    // События рта: 1 проверка кляпа, 2 дыши носом, 3 обе руки, 4 любуется, 5 попить, 6 узлы, 7 повторное заклеивание, 8 тссс, 9 намотка
    private UUID captive;
    private BlockPos lair;
    private int struggle, cooldown, speechTime, dragTime;
    private boolean lastLeft, onPost, away;
    private int lairTime, clothTime, hideCooldown, guard, muzzle, lastMumble;
    private boolean tied, gagged;
    private int handTime, hideTime, noise;
    private boolean atLair;
    private Vec3 flee = Vec3.ZERO;
    private int eventTime, eventCooldown, mumbleRecent, waterCooldown, postEventCooldown;

    private static final EntityDataAccessor<Boolean> COVERING = SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> GAG = SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> EVENT = SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LEADING = SynchedEntityData.defineId(CaptorEntity.class, EntityDataSerializers.BOOLEAN);

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COVERING, false);
        builder.define(VARIANT, 0);
        builder.define(GAG, 0);
        builder.define(EVENT, 0);
        builder.define(LEADING, false);
    }

    public boolean isCovering() { return entityData.get(COVERING); }
    public int getVariant() { return entityData.get(VARIANT); }
    public int getGag() { return entityData.get(GAG); }
    public int getEvent() { return entityData.get(EVENT); }
    public boolean isLeading() { return entityData.get(LEADING); }
    public void setVariant(int v) {
        entityData.set(VARIANT, Mth.clamp(v, 0, 3));
        setCustomName(baseName());
        setCustomNameVisible(true);
    }
    private void cover(boolean v) { entityData.set(COVERING, v); }
    private void gag(int v) { entityData.set(GAG, v); }
    private void event(int v) { entityData.set(EVENT, v); }
    private void leading(boolean v) { entityData.set(LEADING, v); }

    private Component baseName() { return Component.literal(NAMES[getVariant()]).withStyle(COLORS[getVariant()]); }

    @Override
    public boolean isPushable() { return !isCovering() && super.isPushable(); }
    @Override
    protected void doPush(Entity other) { if (!isCovering()) super.doPush(other); }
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
        setCustomName(Component.literal(gagged ? "Мммф!" : text));
        setCustomNameVisible(true);
        speechTime = 50;
        if (captive != null && level().getPlayerByUUID(captive) instanceof ServerPlayer p) {
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(text)));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
        }
    }

    // tape gag из kidnap после руки; cloth gag (надёжнее) если много мычит в убежище
    private void wearGag(ServerPlayer p) {
        if (getGag() >= 4) wear(p, EquipmentSlot.HEAD, Captive.knap("knap_cloth_silver"));
        else if (getGag() == 3) wear(p, EquipmentSlot.HEAD, Captive.knap("knap_tape_silver"));
        else wear(p, EquipmentSlot.HEAD, Captive.HAND.get());
    }

    // Приглушённость мычания зависит от того, чем и насколько плотно закрыт рот
    private void mumbleSound(Player p) {
        int g = getGag();
        float vol = Math.max(0.18F, 0.6F - 0.09F * g);
        float pitch = Math.max(0.35F, 0.7F - 0.07F * g);
        level().playSound(null, p.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, vol, pitch);
    }

    void mumble(Player p) {
        p.displayClientMessage(Component.literal("Мммф! Ммм!"), true);
        if (onPost) {
            if (tickCount - lastMumble < 20) return;
            lastMumble = tickCount;
        }
        mumbleSound(p);
        if (onPost) {
            if (!away && distanceTo(p) < 2.5) {
                muzzle = 40; away = false; guard = 100;
                noise = Math.max(0, noise - 15);
                say("Даже не думай! Тссс!");
            } else {
                noise += getGag() >= 4 ? 3 : 4;
                if (random.nextInt(6) == 0) { away = false; guard = 100; say("Я всё слышу! Тихо там!"); }
            }
            return;
        }
        mumbleRecent++;
        struggle = Math.max(0, struggle - 10);
        noise++;
        if (getGag() >= 3 && mumbleRecent >= 3 && eventTime == 0) {
            eventTime = 100; event(3); cover(true);
            say("Даже не думай. Обе руки — и ни звука.");
            return;
        }
        say(hideTime > 0 ? "Тихо!! Тссс!" : random.nextInt(3) == 0 ? THREATS[random.nextInt(THREATS.length)] : "Молчи! Shut up!");
    }

    boolean bind(boolean tape) {
        if (captive != null || (tape ? gagged : tied)) return false;
        if (tape) gagged = true; else tied = true;
        getNavigation().stop();
        say("Эй! Отпусти!");
        return true;
    }

    @Override
    protected InteractionResult mobInteract(Player p, InteractionHand hand) {
        if ((tied || gagged) && p.getItemInHand(hand).isEmpty()) {
            if (!level().isClientSide()) {
                tied = gagged = false;
                cooldown = 200;
                say("Ещё увидимся...");
            }
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(p, hand);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (speechTime > 0 && --speechTime == 0) { setCustomName(baseName()); setCustomNameVisible(true); }
        if (cooldown > 0) cooldown--;
        if (tied) { getNavigation().stop(); setPose(Pose.STANDING); return; }
        if (captive != null) { hold(level); return; }
        setPose(Pose.STANDING);
        if (cooldown > 0) return;
        Player p = level.getNearestPlayer(this, 40);
        if (p == null || p.isCreative() || p.isSpectator() || holderOf(p) != null) return;
        Vec3 toMe = position().subtract(p.position()).normalize();
        boolean seen = p.getLookAngle().dot(toMe) > 0.3 && p.hasLineOfSight(this);
        if (!seen && distanceTo(p) < 12) {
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
        struggle = dragTime = handTime = hideTime = noise = 0;
        mumbleRecent = 0; eventTime = 0; event(0); eventCooldown = 500; waterCooldown = 1200;
        hiding(false);
        gag(1);
        setPose(Pose.STANDING);
        cover(true);
        p.stopRiding();
        modify(p, Attributes.MOVEMENT_SPEED, true);
        modify(p, Attributes.JUMP_STRENGTH, true);
        say("Тссс... не кричи.");
    }

    private void hiding(boolean v) { if (v) hideTime = Math.max(hideTime, 1); else hideTime = 0; }

    private static void modify(Player p, net.minecraft.core.Holder<Attribute> attribute, boolean add) {
        AttributeInstance a = p.getAttribute(attribute);
        if (a == null) return;
        if (add) a.addOrUpdateTransientModifier(new AttributeModifier(BOUND, -0.95, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else a.removeModifier(BOUND);
    }

    private static void wear(ServerPlayer p, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        var old = p.getItemBySlot(slot);
        if (old.is(item)) return;
        if (!old.isEmpty() && !Captive.isWorn(old)) p.getInventory().placeItemBackInInventory(old.copy());
        p.setItemSlot(slot, new net.minecraft.world.item.ItemStack(item));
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
        onPost = away = atLair = false;
        hideTime = 0;
        lairTime = clothTime = muzzle = 0;
        eventTime = 0; event(0); leading(false);
        gag(0);
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        if (p != null) {
            p.removeEffect(MobEffects.BLINDNESS);
            p.removeEffect(MobEffects.DARKNESS);
            if (Captive.isKnap(p.getItemBySlot(EquipmentSlot.HEAD))) p.setItemSlot(EquipmentSlot.HEAD, net.minecraft.world.item.ItemStack.EMPTY);
            if (Captive.isKnap(p.getItemBySlot(EquipmentSlot.CHEST))) p.setItemSlot(EquipmentSlot.CHEST, net.minecraft.world.item.ItemStack.EMPTY);
        }
        cover(false);
        setPose(Pose.STANDING);
        cooldown = 200;
    }

    private void post(ServerLevel level, ServerPlayer p) {
        Vec3 spot = new Vec3(lair.getX() + 0.5, lair.getY(), lair.getZ() - 0.5);
        if (p.position().distanceToSqr(spot) > 0.04) p.teleportTo(spot.x, spot.y, spot.z);
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked = true;
        wear(p, EquipmentSlot.HEAD, Captive.BLIND.get());
        wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
        if (getGag() < 3) gag(3);

        // Верёвка от игрока к столбу — видно, что именно привязан
        if (tickCount % 2 == 0) {
            Vec3 postTop = new Vec3(lair.getX() + 0.5, lair.getY() + 1.0, lair.getZ() - 1.5);
            Vec3 from = p.position().add(0, 0.9, 0);
            Vec3 pull = postTop.subtract(from);
            for (int i = 1; i < 6; i++) {
                Vec3 pt = from.add(pull.scale(i / 6.0));
                level.sendParticles(new DustParticleOptions(0x8B5A2B, 0.7F), pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
            }
        }

        if (eventTime > 0) { postEvent(level, p, spot); return; }
        if (postEventCooldown > 0) postEventCooldown--;
        if (postEventCooldown == 0 && away && muzzle == 0) {
            postEventCooldown = 600; eventTime = 80; event(6); away = false; guard = 120;
        }

        if (--guard <= 0) {
            away = !away;
            guard = away ? 160 + random.nextInt(120) : 100;
            p.displayClientMessage(Component.literal(away ? "*шаги удаляются...*" : "*шаги приближаются...*"), false);
            level.playSound(null, p.blockPosition(), SoundEvents.WOOD_STEP, SoundSource.HOSTILE, 1F, 0.8F);
        }
        if (muzzle > 0) {
            muzzle--;
            getNavigation().stop();
            setPos(spot.x, spot.y, spot.z + 0.55);
            setYRot(180); setYBodyRot(180); setYHeadRot(180);
        } else if (tickCount % 10 == 0) {
            getNavigation().moveTo(spot.x, spot.y, spot.z + (away ? 8 : 1.3), 0.8);
        }
        cover(muzzle > 0);

        if (tickCount % 20 == 0 && noise > 0) noise -= 2;
        int bars = Math.min(20, Math.max(0, noise) / 5);
        p.displayClientMessage(Component.literal("N — мычать. Услышат: [" + "|".repeat(bars) + ".".repeat(20 - bars) + "]"), true);
        if (noise >= 100) {
            release();
            p.displayClientMessage(Component.literal("Тебя услышали и освободили! Она сбежала."), false);
            discard();
        }
    }

    // Событие у столба: подходит, подтягивает узлы, поправляет повязку
    private void postEvent(ServerLevel level, ServerPlayer p, Vec3 spot) {
        boolean regag = getEvent() == 7;
        int dur = regag ? 60 : 80;
        int t = dur - eventTime;
        getNavigation().stop();
        placeAt(spot, 0, 1.1);
        cover(regag);
        if (regag) {
            if (t == 20) say("Проснулся? Проверим, что всё держит.");
            if (t == 40) {
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.HOSTILE, 0.8F, 1.2F);
                say("Тссс. Лента на месте. Сиди тихо.");
            }
        } else {
            if (t == 20) say("Сиди тихо. Не дёргайся.");
            if (t == 35) {
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.HOSTILE, 0.8F, 0.7F);
                say("Так... узлы потуже. И повязку поправлю.");
            }
            if (t == 60) level.playSound(null, p.blockPosition(), SoundEvents.WOOL_PLACE, SoundSource.HOSTILE, 0.7F, 0.9F);
        }
        if (--eventTime == 0) { event(0); cover(false); away = true; guard = 160; }
    }

    private void standBehind(Player p) {
        Vec3 spot = p.position().subtract(Vec3.directionFromRotation(0, p.getYRot()).scale(0.45));
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        setPos(spot.x, spot.y, spot.z);
        setYRot(p.getYRot()); setYBodyRot(p.getYRot()); setYHeadRot(p.getYRot());
    }

    private void hold(ServerLevel level) {
        if (!(level.getPlayerByUUID(captive) instanceof ServerPlayer p) || !p.isAlive() || p.isCreative() || p.isSpectator()) {
            release();
            return;
        }
        if (onPost) { post(level, p); return; }
        var input = p.getLastClientInput();
        if (input.left() != input.right() && input.left() != lastLeft) {
            lastLeft = input.left();
            struggle += clothTime > 140 ? 1 : getGag() >= 3 ? 3 : 5;
        }
        if (tickCount % 4 == 0 && struggle > 0) struggle--;
        struggle = Math.min(struggle, 90); // девочка всегда побеждает: почти-побег, но не побег
        if (struggle >= 88 && tickCount % 20 == 0) {
            struggle = 25;
            cover(true);
            if (getGag() >= 3 && getGag() < 4) { gag(4); wearGag(p); level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F); }
            say("Куда дёргаешься? Тссс. Теперь плотнее.");
        }
        if (struggle >= 100) {
            boolean early = getGag() < 3;
            release();
            if (early) cooldown = 100;
            p.displayClientMessage(Component.literal("Ты вырвался! Беги!"), true);
            say("Стой! Я всё равно заклею тебе рот!");
            return;
        }
        if (mumbleRecent > 0 && tickCount % 20 == 0) mumbleRecent--;
        String bar = " [" + "|".repeat(struggle / 5) + ".".repeat(20 - struggle / 5) + "] A/D";

        if (getGag() < 3) { // этап 1: рука на рту, 8 секунд
            gag(1);
            wear(p, EquipmentSlot.HEAD, Captive.HAND.get());
            standBehind(p);
            p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
            p.hurtMarked = true;
            handTime++;
            p.displayClientMessage(Component.literal("Рот зажат рукой " + (8 - handTime / 20) + "с" + bar), true);
            if (handTime == 45) say("Тссс... тише, тише.");
            if (handTime == 90) say("Не замолчишь, заклею тебе рот.");
            if (handTime == 130) say("Сейчас вставлю тебе кляп...");
            if (handTime >= 160) {
                gag(3);
                struggle = 0;
                cover(false);
                if (lair == null) buildLair(level);
                wearGag(p);
                wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
                level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F);
                say("Всё. Теперь помолчишь.");
                eventCooldown = 500;
            }
            return;
        }
        if (hideCooldown > 0) hideCooldown--;
        if (atLair) { lairStage(level, p); return; }
        if (hideTime == 0 && hideCooldown == 0 && tickCount % 10 == 0) {
            var people = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, getBoundingBox().inflate(12),
                e -> e.getType() == EntityType.VILLAGER || e.getType() == EntityType.IRON_GOLEM || e.getType() == EntityType.WANDERING_TRADER);
            if (!people.isEmpty()) {
                Vec3 from = p.position().subtract(people.get(0).position());
                flee = new Vec3(from.x, 0, from.z).normalize();
                hideTime = 1;
                noise = 0;
                say("Тссс... замри. Там люди.");
            }
        }
        if (hideTime > 0) { hide(level, p); return; }

        if (eventTime > 0) { mouthEvent(level, p); return; }
        if (eventCooldown > 0) eventCooldown--;
        if (waterCooldown > 0) waterCooldown--;
        if (eventCooldown == 0) startMouthEvent(level, p);

        wearGag(p);
        wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
        cover(false);
        setPose(Pose.STANDING);
        p.displayClientMessage(Component.literal("Связан и заклеен" + bar), true);

        double dx = lair.getX() + 0.5 - getX(), dz = lair.getZ() + 0.5 - getZ();
        if (dx * dx + dz * dz < 144 || ++dragTime > 300) { enterLair(level, p); return; }
        if (tickCount % 10 == 0) getNavigation().moveTo(lair.getX() + 0.5, lair.getY(), lair.getZ() + 0.5, 0.8);
        leading(true);

        Vec3 pull = position().subtract(p.position());
        double dist = pull.length();
        if (dist > 8) {
            p.teleportTo(getX(), getY(), getZ());
        } else if (dist > 2.5) {
            Vec3 v = pull.normalize().scale(0.3);
            p.setDeltaMovement(v.x, pull.y > 0.5 ? 0.42 : p.getDeltaMovement().y, v.z);
            p.hurtMarked = true;
        }
        if (tickCount % 2 == 0) {
            for (int i = 1; i < 8; i++) {
                Vec3 point = p.position().add(pull.scale(i / 8.0));
                level.sendParticles(new DustParticleOptions(0x8B5A2B, 0.6F), point.x, point.y + 1.0, point.z, 1, 0, 0, 0, 0);
            }
        }
        if (tickCount % 70 == 0) say(LINES[random.nextInt(LINES.length)]);
    }

    private void startMouthEvent(ServerLevel level, ServerPlayer p) {
        eventCooldown = 600 + random.nextInt(400);
        int roll = random.nextInt(10);
        if (waterCooldown == 0 && roll < 2) { eventTime = 100; event(5); waterCooldown = 2400; }
        else if (roll < 4) { eventTime = 70; event(1); }
        else if (roll < 6) { eventTime = 70; event(2); }
        else if (roll < 8) { eventTime = 50; event(8); }
        else if (atLair) { eventTime = 90; event(4); }
        else { eventTime = 60; event(9); }
        getNavigation().stop();
        leading(false);
    }

    // События со ртом во время волока и в логове
    private void mouthEvent(ServerLevel level, ServerPlayer p) {
        int e = getEvent();
        int dur = e == 5 ? 100 : e == 4 ? 90 : e == 3 ? 100 : e == 1 || e == 2 ? 70 : e == 9 ? 60 : 50;
        int t = dur - eventTime;
        getNavigation().stop();
        leading(false);
        if (e != 3) cover(false);
        placeAt(p.position(), 0, e == 4 ? 1.4 : 1.0);
        switch (e) {
            case 1 -> { // проверка кляпа
                if (t == 25) say("Так... не болтается?");
                if (t == 45) {
                    if (mumbleRecent > 0 && getGag() < 4) {
                        gag(4); wearGag(p);
                        level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F);
                        say("Мычал? " + THREATS[random.nextInt(THREATS.length)]);
                    } else say("Хорошо держит. Молодец.");
                }
            }
            case 2 -> { // дыши носом
                cover(true);
                if (t == 25) say("Дыши носом. Медленно... вот так.");
                if (t == 50) say("Умница. Спокойно.");
            }
            case 3 -> { // обе руки на рту
                cover(true);
                standBehind(p);
                p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
                p.hurtMarked = true;
                if (t == 30) say("Тссс. Ни звука.");
            }
            case 4 -> { // любуется работой
                setPose(Pose.CROUCHING);
                if (t == 20) say("Какая красота. И ни звука.");
                if (t == 60) say("Моя работа. Любуюсь.");
            }
            case 5 -> { // даёт попить и заклеивает обратно
                if (t == 25) { wear(p, EquipmentSlot.HEAD, Captive.HAND.get()); say("Пей. Только тихо."); }
                if (t == 45) level.playSound(null, p.blockPosition(), SoundEvents.GENERIC_DRINK.value(), SoundSource.PLAYERS, 0.8F, 1F);
                if (t == 70) { wearGag(p); level.playSound(null, p.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.4F); say("Молодец. А теперь снова молчи."); }
            }
            case 8 -> { // тссс
                if (t == 15) say("Тссс...");
            }
            case 9 -> { // намотка дополнительного слоя
                if (t == 20 && getGag() < 4) { gag(4); wearGag(p); level.playSound(null, p.blockPosition(), SoundEvents.WOOL_PLACE, SoundSource.HOSTILE, 1F, 0.8F); say(CLOTH_THREATS[random.nextInt(CLOTH_THREATS.length)]); }
            }
        }
        if (--eventTime == 0) { event(0); setPose(Pose.STANDING); cover(false); }
    }

    private void hide(ServerLevel level, ServerPlayer p) {
        hideTime++;
        gag(1);
        wear(p, EquipmentSlot.HEAD, Captive.HAND.get());
        wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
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
        p.displayClientMessage(Component.literal("Зови на помощь (N): " + noise + "/12"), true);
        if (noise >= 12) {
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
        leading(false);
        setPose(Pose.STANDING);
        p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 30, 0, false, false));
        Vec3 s = spot();
        p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true);
        placeAt(s, 0, 1.6);
        gag(3);
        wearGag(p);
        wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
        say("Вот мы и дома.");
    }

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
        wear(p, EquipmentSlot.CHEST, Captive.knap("knap_ropes_white"));
        if (clothTime > 0 || ++lairTime > 400) { sleepCloth(level, p, s); return; }
        wearGag(p);
        if (getGag() == 3 && mumbleRecent >= 3) { // часто мычишь в убежище → меняет скотч на тряпку
            gag(4);
            wearGag(p);
            level.playSound(null, p.blockPosition(), SoundEvents.WOOL_PLACE, SoundSource.HOSTILE, 1F, 0.8F);
            say(CLOTH_THREATS[random.nextInt(CLOTH_THREATS.length)]);
        }
        if (eventTime > 0) { mouthEvent(level, p); return; }
        if (eventCooldown > 0) eventCooldown--;
        if (waterCooldown > 0) waterCooldown--;
        if (eventCooldown == 0) startMouthEvent(level, p);
        placeAt(s, 0, 1.6);
        if (tickCount % 90 == 0) say(LINES[random.nextInt(LINES.length)]);
        p.displayClientMessage(Component.literal("Вырывайся: A/D [" + "|".repeat(struggle / 5) + ".".repeat(20 - struggle / 5) + "]"), true);
    }

    private void sleepCloth(ServerLevel level, ServerPlayer p, Vec3 s) {
        int t = ++clothTime;
        if (t == 1) {
            eventTime = 0; event(0); leading(false);
            setItemSlot(EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(Captive.CLOTH.get()));
            p.teleportTo(level, s.x, s.y, s.z, Set.of(), 0F, 0F, true);
            say("Кажется, кому-то пора спать...");
        }
        if (t <= 80) {
            placeAt(s, 0, 1.6 - 0.6 * t / 80.0);
            if (t == 60) say("Тихо, тихо... смотри, что у меня есть.");
        } else if (t <= 140) {
            placeAt(s, Math.PI * (t - 80) / 60.0, 1.0 - 0.5 * (t - 80) / 60.0);
            if (t % 12 == 0) level.playSound(null, p.blockPosition(), SoundEvents.WOOD_STEP, SoundSource.HOSTILE, 0.6F, 0.8F);
            if (t == 100) say("Не крутись. Тихо... тихо...");
        } else {
            cover(true);
            standBehind(p);
            wear(p, EquipmentSlot.HEAD, Captive.CLOTH_WORN.get());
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
        int sleep = Math.min(20, Math.max(0, t - 140) / 12);
        p.displayClientMessage(Component.literal("Глаза слипаются [" + "|".repeat(sleep) + ".".repeat(20 - sleep) + "]"), true);
        if (t < 390) return;

        level.setBlockAndUpdate(lair.offset(0, 0, -2), Blocks.SPRUCE_FENCE.defaultBlockState());
        level.setBlockAndUpdate(lair.offset(0, 1, -2), Blocks.SPRUCE_FENCE.defaultBlockState());
        onPost = true;
        away = false;
        guard = 100;
        noise = muzzle = clothTime = 0;
        postEventCooldown = 400;
        setItemSlot(EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        cover(false);
        p.removeEffect(MobEffects.BLINDNESS);
        p.removeEffect(MobEffects.DARKNESS);
        wear(p, EquipmentSlot.HEAD, Captive.BLIND.get());
        say("Выспался? Теперь сиди тихо.");
        p.displayClientMessage(Component.literal("Ты очнулся у столба с завязанными глазами. Мычи (N), когда она уходит!"), false);
    }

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
    public void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putInt("Variant", getVariant());
        out.putInt("Gag", getGag());
        out.putInt("Tied", tied ? 1 : 0);
        out.putInt("Gagged", gagged ? 1 : 0);
        if (lair != null) out.putLong("Lair", lair.asLong());
    }

    @Override
    public void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        setVariant(in.getInt("Variant").orElse(0));
        gag(in.getInt("Gag").orElse(0));
        tied = in.getInt("Tied").orElse(0) != 0;
        gagged = in.getInt("Gagged").orElse(0) != 0;
        in.getLong("Lair").ifPresent(l -> lair = BlockPos.of(l));
        setCustomName(baseName());
        setCustomNameVisible(true);
    }

    @Override
    public void remove(RemovalReason reason) {
        release();
        super.remove(reason);
    }
}
