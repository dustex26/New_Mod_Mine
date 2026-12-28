package com.vlad.captive.mixin;

import com.vlad.captive.Captive;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Руки за спиной, пока на теле верёвки
@Mixin(HumanoidModel.class)
public class HumanoidModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"), require = 0)
    private void captive$tiedArms(HumanoidRenderState state, CallbackInfo ci) {
        if (!state.chestEquipment.is(Captive.ROPES.get())) return;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        model.rightArm.xRot = 0.8F;
        model.rightArm.yRot = 1.1F;
        model.rightArm.zRot = 0;
        model.leftArm.xRot = 0.8F;
        model.leftArm.yRot = -1.1F;
        model.leftArm.zRot = 0;
        model.rightLeg.xRot = model.rightLeg.zRot = 0;
        model.leftLeg.xRot = model.leftLeg.zRot = 0;
    }
}
