package com.vlad.captive;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.client.model.HumanoidModel;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@Mod(value = Captive.ID, dist = Dist.CLIENT)
public class CaptiveClient {
    private static final ResourceLocation[] SKINS = java.util.stream.Stream.of("alisa", "mila", "nika", "sonya")
        .map(n -> ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/captor/" + n + ".png"))
        .toArray(ResourceLocation[]::new);

    // Привязанный к столбу не может развернуться спиной вперёд
    private static void holdAtPost() {
        var p = Minecraft.getInstance().player;
        if (p == null || !p.getItemBySlot(EquipmentSlot.LEGS).is(Captive.POST.get())) return;
        float yaw = Mth.clamp(Mth.wrapDegrees(p.getYRot()), -60F, 60F);
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setYHeadRot(yaw);
        p.setYBodyRot(0F);
        p.yBodyRotO = 0F;
    }

    private static final KeyMapping MUMBLE = new KeyMapping("key.captive.mumble", GLFW.GLFW_KEY_N, KeyMapping.Category.MISC);

    public CaptiveClient(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.AddLayers e) -> {
            for (var skin : e.getSkins()) {
                var renderer = e.getPlayerRenderer(skin);
                if (renderer != null) renderer.addLayer(new BondageLayer<>(renderer));
            }
        });
        bus.addListener((RegisterKeyMappingsEvent e) -> e.register(MUMBLE));
        // Связанный не видит своих рук от первого лица: они за спиной
        NeoForge.EVENT_BUS.addListener((RenderHandEvent e) -> {
            var p = Minecraft.getInstance().player;
            if (p != null && p.getItemBySlot(EquipmentSlot.CHEST).is(Captive.ROPES.get())) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            holdAtPost();
            while (MUMBLE.consumeClick()) ClientPacketDistributor.sendToServer(new Mumble());
        });
        bus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerEntityRenderer(Captive.CAPTOR.get(),
            ctx -> new HumanoidMobRenderer<CaptorEntity, State, Model>(ctx, new Model(ctx.bakeLayer(ModelLayers.PLAYER_SLIM)), 0.5F) {
                { addLayer(new BondageLayer<>(this)); } // чтобы на ней тоже было видно

                @Override
                public State createRenderState() { return new State(); }

                @Override
                public void extractRenderState(CaptorEntity girl, State state, float partialTick) {
                    super.extractRenderState(girl, state, partialTick);
                    state.cover = Mth.lerp(partialTick, girl.coverAnimO, girl.coverAnim);
                    state.shush = Mth.lerp(partialTick, girl.shushAnimO, girl.shushAnim);
                    state.check = Mth.lerp(partialTick, girl.checkAnimO, girl.checkAnim);
                    state.hold = Mth.lerp(partialTick, girl.holdAnimO, girl.holdAnim);
                    state.show = Mth.lerp(partialTick, girl.showAnimO, girl.showAnim);
                    state.variant = girl.variant();
                }

                @Override
                public ResourceLocation getTextureLocation(State state) { return SKINS[state.variant]; }
            }));
    }

    static class State extends HumanoidRenderState { float cover, shush, check, hold, show; int variant; }

    static class Model extends HumanoidModel<State> {
        Model(ModelPart root) { super(root); }

        private static void pose(ModelPart arm, float t, float x, float y) {
            arm.xRot = Mth.lerp(t, arm.xRot, x);
            arm.yRot = Mth.lerp(t, arm.yRot, y);
            arm.zRot = Mth.lerp(t, arm.zRot, 0F);
        }

        @Override
        public void setupAnim(State state) {
            super.setupAnim(state);
            if (state.shush > 0) { // палец к губам, голова чуть набок
                pose(rightArm, state.shush, -2.0F, -0.75F);
                head.zRot = 0.14F * state.shush;
            }
            if (state.check > 0) { // обеими руками подтягивает узлы
                float tug = Mth.sin(state.ageInTicks * 0.5F) * 0.3F;
                pose(rightArm, state.check, -1.1F + tug, -0.25F);
                pose(leftArm, state.check, -1.1F - tug, 0.25F);
                head.xRot = Mth.lerp(state.check, head.xRot, 0.4F);
            }
            if (state.hold > 0) { // держит его руки сзади и покачивает
                float sway = Mth.sin(state.ageInTicks * 0.2F) * 0.08F;
                pose(rightArm, state.hold, -0.75F + sway, -0.35F);
                pose(leftArm, state.hold, -0.75F - sway, 0.35F);
                head.zRot = 0.16F * state.hold;
                head.xRot = Mth.lerp(state.hold, head.xRot, 0.2F);
            }
            if (state.show > 0) { // поднимает скотч напоказ, рука на бедре
                pose(rightArm, state.show, -1.45F + Mth.sin(state.ageInTicks * 0.15F) * 0.08F, 0.15F);
                leftArm.zRot = Mth.lerp(state.show, leftArm.zRot, -0.45F);
                head.zRot = -0.18F * state.show;
            }
            if (state.cover > 0) { // ладонь у рта, вторая рука держит
                head.zRot = Mth.sin(state.ageInTicks * 0.12F) * 0.09F * state.cover; // посмеивается
                pose(rightArm, state.cover, -1.75F, -0.48F);
                pose(leftArm, state.cover, -1.05F, 0.65F);
            }
        }
    }
}
