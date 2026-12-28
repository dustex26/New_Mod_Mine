package com.vlad.captive;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class BindItem extends Item {
    private final String id;

    public BindItem(Properties props, String id) {
        super(props);
        this.id = id;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof CaptorEntity girl)) return InteractionResult.PASS;
        if (!player.level().isClientSide()) {
            if (!girl.apply(id, player)) return InteractionResult.FAIL;
            stack.consume(1, player);
        }
        return InteractionResult.SUCCESS;
    }
}
