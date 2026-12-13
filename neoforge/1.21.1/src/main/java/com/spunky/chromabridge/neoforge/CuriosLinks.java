package com.spunky.chromabridge.neoforge;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

final class CuriosLinks {
    private CuriosLinks() {
    }

    static List<NativeChat.EquippedStack> equipped(Player player) {
        if (player == null) {
            return List.of();
        }
        List<NativeChat.EquippedStack> equipped = new ArrayList<>();
        CuriosApi.getCuriosInventory(player).ifPresent(handler -> handler.getCurios().forEach((identifier, slot) -> {
            append(equipped, slot.getStacks(), "Curios Slot: " + identifier);
            append(equipped, slot.getCosmeticStacks(), "Curios Cosmetic Slot: " + identifier);
        }));
        return List.copyOf(equipped);
    }

    private static void append(List<NativeChat.EquippedStack> equipped, IDynamicStackHandler stacks, String label) {
        for (int index = 0; index < stacks.getSlots(); index++) {
            ItemStack stack = stacks.getStackInSlot(index);
            if (!stack.isEmpty()) {
                equipped.add(new NativeChat.EquippedStack(stack, label + " #" + (index + 1)));
            }
        }
    }
}
