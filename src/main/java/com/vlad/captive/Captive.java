package com.vlad.captive;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Captive.ID)
public class Captive {
    public static final String ID = "captive";
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);

    public static final DeferredItem<BindItem> ROPE = ITEMS.registerItem("rope", p -> new BindItem(p, false));
    public static final DeferredItem<BindItem> TAPE = ITEMS.registerItem("tape", p -> new BindItem(p, true));
    // Надеваются на связанного игрока, чтобы это было видно на скине
    public static final DeferredItem<Item> GAG = ITEMS.registerItem("gag_worn", p -> new Item(worn(p, EquipmentSlot.HEAD, "gag", "gag")));
    public static final DeferredItem<Item> GAG2 = ITEMS.registerItem("gag_worn2", p -> new Item(worn(p, EquipmentSlot.HEAD, "gag2", "gag")));
    public static final DeferredItem<Item> HAND = ITEMS.registerItem("hand_worn", p -> new Item(worn(p, EquipmentSlot.HEAD, "hand", "hand")));
    public static final DeferredItem<Item> BLIND = ITEMS.registerItem("blind_worn", p -> new Item(worn(p, EquipmentSlot.HEAD, "blind", "blind")));
    public static final DeferredItem<Item> CLOTH = ITEMS.registerItem("cloth", Item::new);
    public static final DeferredItem<Item> CLOTH_WORN = ITEMS.registerItem("cloth_worn", p -> new Item(worn(p, EquipmentSlot.HEAD, "cloth", "cloth")));
    public static final DeferredItem<Item> ROPES = ITEMS.registerItem("ropes_worn", p -> new Item(worn(p, EquipmentSlot.CHEST, "ropes", null)));

    // Предметы из kidnap-мода (все цвета tape/cloth/ropes), доступны в инвентаре
    public static final java.util.List<DeferredItem<Item>> KNAP = new java.util.ArrayList<>();
    public static final java.util.Map<String, DeferredItem<Item>> KNAP_BY_NAME = new java.util.HashMap<>();

    public static Item knap(String name) {
        DeferredItem<Item> d = KNAP_BY_NAME.get(name);
        return d != null ? d.get() : GAG.get();
    }

    private void regKnap(String name, KidnapItem.Kind kind) {
        DeferredItem<Item> item = ITEMS.registerItem(name, p -> new KidnapItem(p, kind));
        KNAP.add(item);
        KNAP_BY_NAME.put(name, item);
    }
    private static final String[] TAPE_COLORS = {"black", "blue", "brown", "caution", "clear", "clear_stuff", "cyan", "green", "light_blue", "lime", "magenta", "orange", "pink", "purple", "red", "silver", "white", "yellow"};
    private static final String[] CLOTH_COLORS = {"black", "blue", "brown", "cyan", "gray", "green", "light_blue", "lime", "magenta", "orange", "pink", "purple", "red", "silver", "white", "yellow"};
    private static final String[] ROPES_COLORS = {"black", "blue", "cyan", "gray", "green", "light_blue", "lime", "magenta", "orange", "pink", "purple", "red", "silver", "white", "yellow"};

    private static Item.Properties worn(Item.Properties p, EquipmentSlot slot, String name, String overlay) {
        var e = Equippable.builder(slot)
            .setAsset(ResourceKey.create(EquipmentAssets.ROOT_ID, ResourceLocation.fromNamespaceAndPath(ID, name)));
        if (overlay != null) e.setCameraOverlay(ResourceLocation.fromNamespaceAndPath(ID, "misc/" + overlay));
        return p.stacksTo(1).component(DataComponents.EQUIPPABLE, e.build());
    }

    static boolean isWorn(ItemStack s) {
        return s.is(GAG.get()) || s.is(GAG2.get()) || s.is(ROPES.get()) || s.is(HAND.get()) || s.is(BLIND.get()) || s.is(CLOTH_WORN.get());
    }

    static boolean isKnap(ItemStack s) {
        if (s.isEmpty()) return false;
        String path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        return path.startsWith("knap_");
    }

    static void strip(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (isWorn(s)) inv.setItem(i, ItemStack.EMPTY);
        }
    }

    public static final DeferredHolder<EntityType<?>, EntityType<CaptorEntity>> CAPTOR = ENTITIES.register("captor",
        () -> EntityType.Builder.of(CaptorEntity::new, MobCategory.CREATURE).sized(0.6F, 1.8F)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(ID, "captor"))));

    public Captive(IEventBus bus) {
        for (String c : TAPE_COLORS) regKnap("knap_tape_" + c, KidnapItem.Kind.TAPE);
        for (String c : CLOTH_COLORS) regKnap("knap_cloth_" + c, KidnapItem.Kind.CLOTH);
        for (String c : ROPES_COLORS) regKnap("knap_ropes_" + c, KidnapItem.Kind.ROPES);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e) -> e.put(CAPTOR.get(), CaptorEntity.createMobAttributes()
            .add(Attributes.MOVEMENT_SPEED, 0.3).add(Attributes.FOLLOW_RANGE, 64).build()));
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                e.accept(ROPE.get());
                e.accept(TAPE.get());
                for (DeferredItem<Item> i : KNAP) e.accept(i.get());
            }
        });

        bus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").playToServer(Mumble.TYPE, Mumble.CODEC, (msg, ctx) -> {
            CaptorEntity c = CaptorEntity.holderOf(ctx.player());
            if (c != null) c.mumble(ctx.player());
        }));

        var game = NeoForge.EVENT_BUS;
        game.addListener(Captive::spawn);
        // Связанный игрок не может писать в чат, бить и пользоваться вещами
        game.addListener((ServerChatEvent e) -> {
            CaptorEntity c = CaptorEntity.holderOf(e.getPlayer());
            if (c != null) {
                e.setCanceled(true);
                c.mumble(e.getPlayer());
            }
        });
        game.addListener((AttackEntityEvent e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
        game.addListener((PlayerInteractEvent.RightClickItem e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
        // Снять kidnap-снаряжение: крадучись + пустая рука
        game.addListener((PlayerInteractEvent.RightClickItem e) -> {
            if (e.isCanceled() || !e.getItemStack().isEmpty() || !e.getEntity().isShiftKeyDown()) return;
            if (e.getEntity().level().isClientSide()) return;
            Player p = (Player) e.getEntity();
            if (isKnap(p.getItemBySlot(EquipmentSlot.HEAD))) p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            if (isKnap(p.getItemBySlot(EquipmentSlot.CHEST))) p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        });
        game.addListener((PlayerInteractEvent.RightClickBlock e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
        game.addListener((PlayerInteractEvent.LeftClickBlock e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
        game.addListener((PlayerInteractEvent.EntityInteract e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
    }

    // Раз в 30 секунд с шансом 50% рядом появляется похитительница
    private static void spawn(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (p.tickCount % 20 == 0 && CaptorEntity.holderOf(p) == null) strip(p); // если вышел из игры связанным
        if (p.tickCount % 600 != 0) return;
        if (p.isCreative() || p.isSpectator() || p.getRandom().nextBoolean()) return;
        ServerLevel level = (ServerLevel) p.level();
        if (!level.getEntitiesOfClass(CaptorEntity.class, p.getBoundingBox().inflate(64)).isEmpty()) return;
        double angle = p.getRandom().nextDouble() * Math.PI * 2;
        int x = (int) (p.getX() + Math.cos(angle) * 22);
        int z = (int) (p.getZ() + Math.sin(angle) * 22);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        CaptorEntity girl = CAPTOR.get().create(level, EntitySpawnReason.EVENT);
        if (girl == null) return;
        girl.setVariant(p.getRandom().nextInt(4));
        girl.setPos(x + 0.5, y, z + 0.5);
        level.addFreshEntity(girl);
    }
}
