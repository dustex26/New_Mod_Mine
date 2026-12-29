package com.vlad.captive;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

// Рисует кляпы и верёвки с той же посадкой, что в Kidnap Mod
public class BondageLayer<S extends HumanoidRenderState, M extends EntityModel<? super S>> extends RenderLayer<S, M> {
    private final HumanoidModel<HumanoidRenderState> head = model(0.058F, true, false, false);
    private final HumanoidModel<HumanoidRenderState> torso = model(0.51F, false, true, false);
    private final HumanoidModel<HumanoidRenderState> legs = model(0.51F, false, false, true);

    private final HumanoidModel<HumanoidRenderState> palm = model(0.09F, true, false, false);
    private final HumanoidModel<HumanoidRenderState> post = postModel();

    public BondageLayer(RenderLayerParent<S, M> parent) { super(parent); }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector nodes, int light, S state, float yaw, float pitch) {
        if (state.isInvisible) return;
        draw(head, state.headEquipment, pose, nodes, light, state);
        draw(torso, state.chestEquipment, pose, nodes, light, state);
        draw(legs, state.feetEquipment, pose, nodes, light, state);
        draw(post, state.legsEquipment, pose, nodes, light, state);
    }

    private void draw(HumanoidModel<HumanoidRenderState> model, ItemStack stack, PoseStack pose,
                      SubmitNodeCollector nodes, int light, S state) {
        var data = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        if (data == null || !Captive.isWorn(stack)) return;
        for (String skin : data.strings()) {
            var texture = ResourceLocation.fromNamespaceAndPath(Captive.ID, "textures/worn/" + skin + ".png");
            var shape = skin.equals("hand") ? palm : model; // ладонь чуть поверх кляпа
            nodes.submitModel(shape, state, pose, shape.renderType(texture), light,
                OverlayTexture.NO_OVERLAY, state.outlineColor, null);
        }
    }

    // Столб за спиной и витки верёвки вокруг тела и столба
    private static HumanoidModel<HumanoidRenderState> postModel() {
        MeshDefinition mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0F);
        PartDefinition root = mesh.getRoot();
        CubeListBuilder none = CubeListBuilder.create();
        PartDefinition h = root.addOrReplaceChild("head", none, PartPose.ZERO);
        h.addOrReplaceChild("hat", none, PartPose.ZERO);
        CubeListBuilder wood = CubeListBuilder.create().texOffs(0, 0).addBox(-2F, -24F, 2.6F, 4F, 48F, 4F).texOffs(16, 0);
        for (float y : new float[]{1F, 4.5F, 8.5F, 15F, 20F}) wood.addBox(-5F, y, -2.8F, 10F, 1F, 10F);
        root.addOrReplaceChild("body", wood, PartPose.ZERO);
        for (String limb : new String[]{"right_arm", "left_arm", "right_leg", "left_leg"}) {
            root.addOrReplaceChild(limb, none, PartPose.ZERO);
        }
        return new HumanoidModel<>(LayerDefinition.create(mesh, 64, 64).bakeRoot());
    }

    private static CubeListBuilder box(boolean on, int u, int v, float x, float y, float z,
                                       int w, int h, int d, float grow, boolean mirror) {
        CubeListBuilder list = CubeListBuilder.create();
        if (on) list.texOffs(u, v).mirror(mirror).addBox(x, y, z, w, h, d, new CubeDeformation(grow));
        return list;
    }

    private static HumanoidModel<HumanoidRenderState> model(float grow, boolean head, boolean torso, boolean legs) {
        MeshDefinition mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0F);
        PartDefinition root = mesh.getRoot();
        PartDefinition h = root.addOrReplaceChild("head", box(head, 0, 0, -4, -8, -4, 8, 8, 8, grow, false), PartPose.ZERO);
        h.addOrReplaceChild("hat", box(head, 32, 0, -4, -8, -4, 8, 8, 8, grow + 0.5F, false), PartPose.ZERO);
        root.addOrReplaceChild("body", box(torso, 16, 16, -4, 0, -2, 8, 12, 4, grow, false), PartPose.ZERO);
        root.addOrReplaceChild("right_arm", box(torso, 40, 16, -3, -2, -2, 4, 12, 4, grow, false), PartPose.offset(-5, 2, 0));
        root.addOrReplaceChild("left_arm", box(torso, 40, 16, -1, -2, -2, 4, 12, 4, grow, true), PartPose.offset(5, 2, 0));
        root.addOrReplaceChild("right_leg", box(legs, 0, 16, -2, 0, -2, 4, 12, 4, grow, false), PartPose.offset(-1.9F, 12, 0));
        root.addOrReplaceChild("left_leg", box(legs, 0, 16, -2, 0, -2, 4, 12, 4, grow, true), PartPose.offset(1.9F, 12, 0));
        return new HumanoidModel<>(LayerDefinition.create(mesh, 64, 32).bakeRoot());
    }
}
