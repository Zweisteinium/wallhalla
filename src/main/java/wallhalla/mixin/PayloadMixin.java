package wallhalla.mixin;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import wallhalla.recon.ServerTraces;

// vanilla throws away what plugins send, so read it before that
@Mixin(targets = "net.minecraft.network.protocol.common.custom.CustomPacketPayload$1")
abstract class PayloadMixin {
    @Inject(method = "decode(Lnet/minecraft/network/FriendlyByteBuf;)Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;", at = @At("HEAD"))
    private void onDecode(FriendlyByteBuf buf, CallbackInfoReturnable<CustomPacketPayload> info) {
        ServerTraces.INSTANCE.onPayload(new FriendlyByteBuf(buf.slice()));
    }
}
