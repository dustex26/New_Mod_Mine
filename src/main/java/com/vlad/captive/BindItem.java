package com.vlad.captive;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class BindItem extends Item {
    private final boolean tape;

    public BindItem(Properties props, boolean tape) {
        super(props);
        this.tape = tape;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof CaptorEntity girl)) return InteractionResult.PASS;
        if (!player.level().isClientSide()) {
            if (!girl.bind(tape)) return InteractionResult.FAIL;
            stack.consume(1, player);
        }
        return InteractionResult.SUCCESS;
    }
}
