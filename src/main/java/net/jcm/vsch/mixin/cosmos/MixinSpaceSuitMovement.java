package net.jcm.vsch.mixin.cosmos;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.distant.cosmos.core.registry.CosmosItems;
import net.distant.cosmos.core.suit.SpaceSuitMovement;
import net.jcm.vsch.items.custom.MagnetBootItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SpaceSuitMovement.class)
public class MixinSpaceSuitMovement {
    @WrapOperation(
            method = "isWearingFullSuit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;")
    )
    private static Item wrapInstanceOf(ItemStack instance, Operation<Item> original) {
        Item result = original.call(instance);
        if (result instanceof MagnetBootItem) {
            result = CosmosItems.SPACE_SUIT_BOOTS.get();
        }
        return result;
    }
}
