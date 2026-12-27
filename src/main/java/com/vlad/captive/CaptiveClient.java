package com.vlad.captive;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

@Mod(value = Captive.ID, dist = Dist.CLIENT)
public class CaptiveClient {
    private static final ResourceLocation[] SKINS = {
        ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/girl/mila.png"),
        ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/girl/sonya.png"),
        ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/girl/nika.png"),
        ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/girl/alisa.png"),
    };
    private static final ResourceLocation ROPES_OVERLAY = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/misc/ropes.png");
    private static final ModelLayerLocation GIRL_LAYER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Captive.ID, "girl"), "main");
    private static final ModelLayerLocation WEAR_LAYER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Captive.ID, "wear"), "main");
    private static final ResourceLocation TEX_GAG = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/gag.png");
    private static final ResourceLocation TEX_GAG2 = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/gag2.png");
    private static final ResourceLocation TEX_HAND = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/hand.png");
    private static final ResourceLocation TEX_CLOTH = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/cloth.png");
    private static final ResourceLocation TEX_BLIND = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/blind.png");
    private static final ResourceLocation TEX_ROPES = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/ropes.png");

    // Что надето на локальном игроке (одиночная игра)
    static int wearGag;
    static boolean wearBlind, wearRopes;
    static ResourceLocation wearHeadTex, wearBodyTex;

    private static final KeyMapping MUMBLE = new KeyMapping("key.captive.mumble", GLFW.GLFW_KEY_N, KeyMapping.Category.MISC);

    // Клиентское сглаживание анимаций: [coverProgress, eventProgress, lastEvent]
    private static final Map<Integer, float[]> ANIM = new HashMap<>();

    public CaptiveClient(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent e) -> e.register(MUMBLE));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            while (MUMBLE.consumeClick()) ClientPacketDistributor.sendToServer(new Mumble());
        });
        bus.addListener((EntityRenderersEvent.RegisterLayerDefinitions e) -> {
            e.registerLayerDefinition(GIRL_LAYER, CaptiveClient::girlLayer);
            e.registerLayerDefinition(WEAR_LAYER, WearModel::createLayer);
        });
        bus.addListener((EntityRenderersEvent.AddLayers e) -> {
            for (PlayerModelType type : e.getSkins()) {
                AvatarRenderer<AbstractClientPlayer> renderer = e.getPlayerRenderer(type);
                if (renderer != null) renderer.addLayer(new WearLayer(renderer, e.getEntityModels()));
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            ItemStack head = mc.player.getItemBySlot(EquipmentSlot.HEAD);
            ItemStack chest = mc.player.getItemBySlot(EquipmentSlot.CHEST);
            wearGag = head.is(Captive.GAG2.get()) ? 4 : head.is(Captive.GAG.get()) ? 3 : head.is(Captive.HAND.get()) ? 1 : head.is(Captive.CLOTH_WORN.get()) ? 2 : 0;
            wearBlind = head.is(Captive.BLIND.get());
            wearRopes = chest.is(Captive.ROPES.get());
            String hp = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(head.getItem()).getPath();
            String cp = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(chest.getItem()).getPath();
            wearHeadTex = wearBlind ? TEX_BLIND : wearGag == 4 ? TEX_GAG2 : wearGag == 3 ? TEX_GAG : wearGag == 1 ? TEX_HAND : wearGag == 2 ? TEX_CLOTH
                : (hp.startsWith("knap_tape_") || hp.startsWith("knap_cloth_")) ? ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/" + hp + ".png") : null;
            wearBodyTex = wearRopes ? TEX_ROPES : cp.startsWith("knap_ropes_") ? ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear/" + cp + ".png") : null;
        });
        bus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerEntityRenderer(Captive.CAPTOR.get(),
            ctx -> new HumanoidMobRenderer<CaptorEntity, State, Model>(ctx, new Model(ctx.bakeLayer(GIRL_LAYER)), 0.5F) {
                @Override
                public State createRenderState() { return new State(); }

                @Override
                public void extractRenderState(CaptorEntity girl, State state, float partialTick) {
                    super.extractRenderState(girl, state, partialTick);
                    state.variant = girl.getVariant();
                    state.covering = girl.isCovering();
                    state.gag = girl.getGag();
                    state.leading = girl.isLeading();
                    state.event = girl.getEvent();
                    float[] a = ANIM.computeIfAbsent(girl.getId(), k -> new float[]{0, 0, -1});
                    a[0] = Mth.clamp(a[0] + (girl.isCovering() ? 0.12F : -0.12F), 0, 1);
                    if (girl.getEvent() != (int) a[2]) { a[1] = 0; a[2] = girl.getEvent(); }
                    a[1] = girl.getEvent() > 0 ? Mth.clamp(a[1] + 0.05F, 0, 1) : 0;
                    state.coverProgress = a[0];
                    state.eventProgress = a[1];
                    if (ANIM.size() > 256) ANIM.clear();
                }

                @Override
                public ResourceLocation getTextureLocation(State state) { return SKINS[state.variant]; }
            }));

        // Верёвки на запястьях от первого лица (camera-overlay работает только для HEAD-слота)
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.options.hideGui) return;
            if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Captive.ROPES.get())) return;
            int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
            e.getGuiGraphics().blit(ROPES_OVERLAY, 0, 0, 0, 0, w, h, 256, 256);
        });
    }

    // Player-модель + объёмные худи/волосы; низ текстуры 64x128 отдан под детали
    static LayerDefinition girlLayer() {
        MeshDefinition mesh = PlayerModel.createMesh(CubeDeformation.NONE, true);
        var head = mesh.getRoot().getChild("head");
        head.addOrReplaceChild("hoodTop", CubeListBuilder.create().texOffs(0, 64).addBox(-5, -9, -5, 10, 1, 10), PartPose.ZERO);
        head.addOrReplaceChild("hoodBack", CubeListBuilder.create().texOffs(0, 76).addBox(-5, -8, 4, 10, 8, 1), PartPose.ZERO);
        head.addOrReplaceChild("hoodSideL", CubeListBuilder.create().texOffs(24, 76).addBox(-5, -8, -5, 1, 8, 9), PartPose.ZERO);
        head.addOrReplaceChild("hoodSideR", CubeListBuilder.create().texOffs(0, 94).addBox(4, -8, -5, 1, 8, 9), PartPose.ZERO);
        head.addOrReplaceChild("bangs", CubeListBuilder.create().texOffs(44, 64).addBox(-4, -8, -5, 8, 2, 1), PartPose.ZERO);
        head.addOrReplaceChild("sideL", CubeListBuilder.create().texOffs(44, 68).addBox(-5, -7, -4, 1, 6, 3), PartPose.ZERO);
        head.addOrReplaceChild("sideR", CubeListBuilder.create().texOffs(52, 68).addBox(4, -7, -4, 1, 6, 3), PartPose.ZERO);
        head.addOrReplaceChild("ahoge", CubeListBuilder.create().texOffs(44, 78).addBox(-0.5F, -10.5F, -0.5F, 1, 2, 1), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 128);
    }

    static class State extends HumanoidRenderState {
        int variant;
        boolean covering;
        boolean leading;
        int gag;
        int event;
        float coverProgress;
        float eventProgress;
    }

    static class Model extends HumanoidModel<State> {
        private final ModelPart hoodTop, hoodBack, hoodSideL, hoodSideR;

        Model(ModelPart root) {
            super(root);
            hoodTop = head.getChild("hoodTop");
            hoodBack = head.getChild("hoodBack");
            hoodSideL = head.getChild("hoodSideL");
            hoodSideR = head.getChild("hoodSideR");
        }

        @Override
        public void setupAnim(State state) {
            super.setupAnim(state);
            boolean hood = state.variant == 0 || state.variant == 3;
            hoodTop.visible = hoodBack.visible = hoodSideL.visible = hoodSideR.visible = hood;

            float cp = state.coverProgress;
            float ease = cp * cp * (3 - 2 * cp);
            if (state.covering || cp > 0.01F) { // плавно поднимает ладонь ко рту и держит
                rightArm.xRot = -1.75F * ease;
                rightArm.yRot = -0.48F * ease;
                rightArm.zRot = 0;
                leftArm.xRot = -1.05F * ease;
                leftArm.yRot = 0.65F * ease;
                leftArm.zRot = 0;
                rightArm.xRot += Mth.sin(state.ageInTicks * 0.1F) * 0.03F * ease; // дыхание руки
                head.xRot += 0.08F * ease;
            }
            switch (state.event) {
                case 1, 2, 5, 6, 7 -> { rightArm.xRot = -1.5F; rightArm.yRot = -0.25F; rightArm.zRot = 0; head.xRot += 0.1F; }
                case 3 -> { rightArm.xRot = -1.7F; rightArm.yRot = -0.35F; leftArm.xRot = -1.7F; leftArm.yRot = 0.35F; rightArm.zRot = 0; leftArm.zRot = 0; }
                case 4 -> { head.xRot += 0.2F; rightArm.xRot = -0.4F; }
                case 8 -> { rightArm.xRot = -2.3F; rightArm.yRot = 0.25F; rightArm.zRot = -0.3F; head.xRot += 0.12F; }
                case 9 -> { rightArm.xRot = -1.6F; rightArm.yRot = Mth.sin(state.eventProgress * Mth.PI * 2) * 0.5F; leftArm.xRot = -1.2F; leftArm.yRot = 0.4F; rightArm.zRot = 0; leftArm.zRot = 0; }
            }
            if (state.leading && !state.covering && state.event == 0) { // ведёт на верёвке, рука вперёд
                rightArm.xRot = -0.9F;
                rightArm.yRot = -0.2F;
            }
        }
    }

    // Снаряжение как в kidnap-моде: humanoid-модель с микро-надуванием 0.05,
    // потому текстура лежит плоско на скине, а не выпуклой коробкой брони.
    static class WearModel extends HumanoidModel<AvatarRenderState> {
        WearModel(ModelPart root) { super(root); }

        static LayerDefinition createLayer() {
            MeshDefinition mesh = PlayerModel.createMesh(new CubeDeformation(0.05F), false);
            return LayerDefinition.create(mesh, 64, 32);
        }
    }

    // Две отдельные модели с фиксированной видимостью: SubmitNodeCollector рендерит
    // отложенно, поэтому менять visible одной модели между submit нельзя — иначе
    // оба прохода читают последнее состояние и кляп уезжает на тело.
    static class WearLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
        private final WearModel headModel, bodyModel;

        WearLayer(AvatarRenderer<AbstractClientPlayer> renderer, net.minecraft.client.model.geom.EntityModelSet models) {
            super(renderer);
            headModel = new WearModel(models.bakeLayer(WEAR_LAYER));
            bodyModel = new WearModel(models.bakeLayer(WEAR_LAYER));
            setVis(headModel, true, false);
            setVis(bodyModel, false, true);
        }

        @Override
        public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, AvatarRenderState state, float netHeadYaw, float headPitch) {
            if (wearHeadTex != null) {
                headModel.setupAnim(state);
                collector.submitModel(headModel, state, poseStack, RenderType.entityCutoutNoCull(wearHeadTex), light, OverlayTexture.NO_OVERLAY, -1, null);
            }
            if (wearBodyTex != null) {
                bodyModel.setupAnim(state);
                collector.submitModel(bodyModel, state, poseStack, RenderType.entityCutoutNoCull(wearBodyTex), light, OverlayTexture.NO_OVERLAY, -1, null);
            }
        }

        private static void setVis(WearModel m, boolean head, boolean body) {
            m.head.visible = head;
            m.hat.visible = head;
            m.body.visible = body;
            m.rightArm.visible = body;
            m.leftArm.visible = body;
            m.rightLeg.visible = false;
            m.leftLeg.visible = false;
        }
    }
}
