package com.vlad.captive;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

// Предметы-кляпы/верёвки из kidnap-мода: ПКМ по себе — надеть
public class KidnapItem extends Item {
    public enum Kind { TAPE, CLOTH, ROPES }

    private final Kind kind;

    public KidnapItem(Properties props, Kind kind) {
        super(props);
        this.kind = kind;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide()) {
            EquipmentSlot slot = kind == Kind.ROPES ? EquipmentSlot.CHEST : EquipmentSlot.HEAD;
            player.setItemSlot(slot, new ItemStack(this));
            level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 1.2F);
        }
        return InteractionResult.SUCCESS;
    }
}
