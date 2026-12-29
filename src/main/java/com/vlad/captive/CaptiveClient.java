package com.vlad.captive;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.client.model.HumanoidModel;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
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
                    state.covering = girl.isCovering();
                    state.variant = girl.variant();
                }

                @Override
                public ResourceLocation getTextureLocation(State state) { return SKINS[state.variant]; }
            }));
    }

    static class State extends HumanoidRenderState { boolean covering; int variant; }

    static class Model extends HumanoidModel<State> {
        Model(ModelPart root) { super(root); }

        @Override
        public void setupAnim(State state) {
            super.setupAnim(state);
            if (!state.covering) return;
            rightArm.xRot = -1.75F; // ладонь у рта
            rightArm.yRot = -0.48F;
            rightArm.zRot = 0;
            leftArm.xRot = -1.05F;  // вторая рука держит
            leftArm.yRot = 0.65F;
            leftArm.zRot = 0;
        }
    }
}
