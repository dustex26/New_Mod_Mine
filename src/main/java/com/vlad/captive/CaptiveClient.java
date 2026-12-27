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
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.player.AbstractClientPlayer;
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
    private static final ResourceLocation WEAR_TEX = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/entity/wear.png");

    // Что надето на локальном игроке (одиночная игра) — для плоского wear-слоя
    static int wearGag;
    static boolean wearBlind, wearRopes;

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
                if (renderer != null) renderer.addLayer(new WearLayer(renderer, new WearModel(e.getEntityModels().bakeLayer(WEAR_LAYER))));
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            ItemStack head = mc.player.getItemBySlot(EquipmentSlot.HEAD);
            wearGag = head.is(Captive.GAG2.get()) ? 4 : head.is(Captive.GAG.get()) ? 3 : head.is(Captive.HAND.get()) ? 1 : head.is(Captive.CLOTH_WORN.get()) ? 2 : 0;
            wearBlind = head.is(Captive.BLIND.get());
            wearRopes = mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Captive.ROPES.get());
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

    // Плоские декали снаряжения поверх модели игрока (без надувания, как в референсе)
    static class WearModel extends EntityModel<AvatarRenderState> {
        final ModelPart head, body;
        final ModelPart piece, wrap, blind, palm, f1, f2, f3, thumb, cloth, knot, strap, rope1, rope2, rope3;

        WearModel(ModelPart root) {
            super(root);
            head = root.getChild("head");
            body = root.getChild("body");
            piece = head.getChild("piece");
            wrap = head.getChild("wrap");
            blind = head.getChild("blind");
            palm = head.getChild("palm");
            f1 = head.getChild("f1");
            f2 = head.getChild("f2");
            f3 = head.getChild("f3");
            thumb = head.getChild("thumb");
            cloth = head.getChild("cloth");
            knot = head.getChild("knot");
            strap = head.getChild("strap");
            rope1 = body.getChild("rope1");
            rope2 = body.getChild("rope2");
            rope3 = body.getChild("rope3");
        }

        static LayerDefinition createLayer() {
            MeshDefinition mesh = new MeshDefinition();
            var root = mesh.getRoot();
            var head = root.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.ZERO);
            head.addOrReplaceChild("piece", CubeListBuilder.create().texOffs(0, 0).addBox(-3, -2, -4.01F, 6, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("wrap", CubeListBuilder.create().texOffs(0, 4).addBox(-4.02F, -2, -4.02F, 8.04F, 2, 8.04F), PartPose.ZERO);
            head.addOrReplaceChild("blind", CubeListBuilder.create().texOffs(0, 16).addBox(-4.02F, -4, -4.02F, 8.04F, 2, 8.04F), PartPose.ZERO);
            head.addOrReplaceChild("palm", CubeListBuilder.create().texOffs(32, 0).addBox(-3, -2, -4.3F, 6, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("f1", CubeListBuilder.create().texOffs(44, 0).addBox(-3, -4, -4.3F, 1, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("f2", CubeListBuilder.create().texOffs(46, 0).addBox(-1, -4, -4.3F, 1, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("f3", CubeListBuilder.create().texOffs(48, 0).addBox(1, -4, -4.3F, 1, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("thumb", CubeListBuilder.create().texOffs(50, 0).addBox(2, -2, -4.3F, 1, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("cloth", CubeListBuilder.create().texOffs(32, 4).addBox(-3, -3, -4.2F, 6, 3, 0), PartPose.ZERO);
            head.addOrReplaceChild("knot", CubeListBuilder.create().texOffs(44, 4).addBox(-1, -2, 4F, 2, 2, 0), PartPose.ZERO);
            head.addOrReplaceChild("strap", CubeListBuilder.create().texOffs(0, 28).addBox(-4.02F, -2, -4.02F, 8.04F, 1, 8.04F), PartPose.ZERO);
            var body = root.addOrReplaceChild("body", CubeListBuilder.create(), PartPose.ZERO);
            body.addOrReplaceChild("rope1", CubeListBuilder.create().texOffs(0, 40).addBox(-4.02F, 2, -2.02F, 8.04F, 1, 4.04F), PartPose.ZERO);
            body.addOrReplaceChild("rope2", CubeListBuilder.create().texOffs(0, 46).addBox(-4.02F, 5, -2.02F, 8.04F, 1, 4.04F), PartPose.ZERO);
            body.addOrReplaceChild("rope3", CubeListBuilder.create().texOffs(0, 52).addBox(-4.02F, 8, -2.02F, 8.04F, 1, 4.04F), PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 64);
        }
    }

    static class WearLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
        private final WearModel model;

        WearLayer(AvatarRenderer<AbstractClientPlayer> renderer, WearModel model) {
            super(renderer);
            this.model = model;
        }

        @Override
        public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, AvatarRenderState state, float netHeadYaw, float headPitch) {
            model.piece.visible = wearGag == 3 || wearBlind;
            model.wrap.visible = wearGag == 4;
            model.blind.visible = wearBlind;
            model.palm.visible = model.f1.visible = model.f2.visible = model.f3.visible = model.thumb.visible = wearGag == 1;
            model.cloth.visible = model.knot.visible = wearGag == 2;
            model.strap.visible = wearGag == 2;
            model.rope1.visible = model.rope2.visible = model.rope3.visible = wearRopes;
            model.head.yRot = netHeadYaw * Mth.DEG_TO_RAD;
            model.head.xRot = headPitch * Mth.DEG_TO_RAD;
            collector.submitModel(model, state, poseStack, getParentModel().renderType(WEAR_TEX), light, OverlayTexture.NO_OVERLAY, -1, null);
        }
    }
}
