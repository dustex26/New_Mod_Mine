package com.vlad.captive;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

// Сообщение серверу: игрок нажал клавишу мычания
public record Mumble() implements CustomPacketPayload {
    public static final Type<Mumble> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Captive.ID, "mumble"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Mumble> CODEC = StreamCodec.unit(new Mumble());

    @Override
    public Type<Mumble> type() { return TYPE; }
}
