package com.vlad.captive;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.component.CustomModelData;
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
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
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

    static final Map<String, DeferredItem<BindItem>> GEAR = new LinkedHashMap<>();
    static {
        for (String id : Gear.IDS) GEAR.put(id, ITEMS.registerItem(id, p -> new BindItem(p, id)));
    }
    // Надеваемые предметы: внешний вид задаётся при надевании
    public static final DeferredItem<Item> GAG = ITEMS.registerItem("gag_worn", p -> new Item(p.stacksTo(1)));
    public static final DeferredItem<Item> ROPES = ITEMS.registerItem("ropes_worn", p -> new Item(p.stacksTo(1)));
    public static final DeferredItem<Item> LEGS = ITEMS.registerItem("legs_worn", p -> new Item(p.stacksTo(1)));
    public static final DeferredItem<Item> HAND = ITEMS.registerItem("hand_worn", p -> new Item(p.stacksTo(1)));
    public static final DeferredItem<Item> BLIND = ITEMS.registerItem("blind_worn", p -> new Item(p.stacksTo(1)));
    public static final DeferredItem<Item> POST = ITEMS.registerItem("post_worn", p -> new Item(p.stacksTo(1)));
    static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, ID);
    static final DeferredHolder<SoundEvent, SoundEvent> HAND_SOUND = sound("mumble_hand");
    static final DeferredHolder<SoundEvent, SoundEvent> GAG_SOUND = sound("mumble_gag");
    static final DeferredHolder<SoundEvent, SoundEvent> RAG_SOUND = sound("mumble_rag");

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(ID, name)));
    }

    public static final DeferredItem<Item> CLOTH = ITEMS.registerItem("cloth", Item::new);
    public static final DeferredItem<Item> CLOTH_WORN = ITEMS.registerItem("cloth_worn", p -> new Item(p.stacksTo(1)));
    static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);

    static {
        TABS.register("kidnap", () -> CreativeModeTab.builder()
            .title(Component.literal("Похищение"))
            .icon(() -> new ItemStack(GEAR.get("ropes").get()))
            .displayItems((params, out) -> GEAR.values().forEach(i -> out.accept(i.get())))
            .build());
    }

    // overlay — картинка перед глазами, skins — картинки на теле
    static ItemStack skinned(Item item, EquipmentSlot slot, String overlay, String... skins) {
        ItemStack stack = new ItemStack(item);
        var e = Equippable.builder(slot) // пустой набор брони: рисует наш слой
            .setAsset(ResourceKey.create(EquipmentAssets.ROOT_ID, ResourceLocation.fromNamespaceAndPath(ID, "none")));
        if (overlay != null) e.setCameraOverlay(ResourceLocation.fromNamespaceAndPath(ID, "misc/" + overlay));
        stack.set(DataComponents.EQUIPPABLE, e.build());
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(skins), List.of()));
        return stack;
    }

    static void strip(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isWorn(inv.getItem(i))) inv.setItem(i, ItemStack.EMPTY);
        }
    }

    static boolean isWorn(ItemStack s) {
        return s.is(GAG.get()) || s.is(ROPES.get()) || s.is(LEGS.get()) || s.is(HAND.get())
            || s.is(BLIND.get()) || s.is(CLOTH_WORN.get()) || s.is(POST.get());
    }

    // Мычащая речь: буквы превращаются в мычание
    static String muffle(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (!Character.isLetter(c)) out.append(c);
            else out.append("аеёиоуыэюяaeiouy".indexOf(Character.toLowerCase(c)) >= 0 ? 'м' : "мнфм".charAt(c % 4));
        }
        return out.toString();
    }

    public static final DeferredHolder<EntityType<?>, EntityType<CaptorEntity>> CAPTOR = ENTITIES.register("captor",
        () -> EntityType.Builder.of(CaptorEntity::new, MobCategory.CREATURE).sized(0.6F, 1.8F)
            .build(ResourceKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(ID, "captor"))));

    public Captive(IEventBus bus) {
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e) -> e.put(CAPTOR.get(), CaptorEntity.createMobAttributes()
            .add(Attributes.MOVEMENT_SPEED, 0.3).add(Attributes.FOLLOW_RANGE, 64).build()));
        TABS.register(bus);
        SOUNDS.register(bus);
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
                e.setMessage(Component.literal(muffle(e.getRawText())));
                c.mumble(e.getPlayer());
            }
        });
        game.addListener((AttackEntityEvent e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
        game.addListener((PlayerInteractEvent.RightClickItem e) -> { if (CaptorEntity.holderOf(e.getEntity()) != null) e.setCanceled(true); });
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
        girl.setPos(x + 0.5, y, z + 0.5);
        level.addFreshEntity(girl);
    }
}
