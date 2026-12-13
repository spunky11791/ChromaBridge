package com.spunky.chromabridge.fabric;

import dev.emi.trinkets.api.TrinketsApi;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.player.Player;

final class TrinketLinks {
    private TrinketLinks() {
    }

    static List<NativeChat.EquippedStack> equipped(Player player) {
        if (player == null) {
            return List.of();
        }
        List<NativeChat.EquippedStack> equipped = new ArrayList<>();
        TrinketsApi.getTrinketComponent(player).ifPresent(component -> component.forEach((slot, stack) -> {
            if (!stack.isEmpty()) {
                var type = slot.inventory().getSlotType();
                equipped.add(new NativeChat.EquippedStack(stack,
                    "Trinkets Slot: " + type.getGroup() + "/" + type.getName() + "/" + (slot.index() + 1)));
            }
        }));
        return List.copyOf(equipped);
    }
}
