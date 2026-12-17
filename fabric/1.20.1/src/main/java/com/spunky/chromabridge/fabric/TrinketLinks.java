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

    static List<List<com.spunky.chromabridge.TooltipText.Segment>> tooltipLines(
        net.minecraft.world.item.ItemStack stack, Player player
    ) {
        if (player == null) {
            return List.of();
        }
        List<List<com.spunky.chromabridge.TooltipText.Segment>> lines = new ArrayList<>();
        try {
            TrinketsApi.getTrinketComponent(player).ifPresent(component -> {
                for (var groupEntry : component.getInventory().entrySet()) {
                    for (var slotEntry : groupEntry.getValue().entrySet()) {
                        var inv = slotEntry.getValue();
                        var type = inv.getSlotType();
                        var ref = new dev.emi.trinkets.api.SlotReference(inv, 0);
                        if (!TrinketsApi.evaluatePredicateSet(type.getValidatorPredicates(), stack, ref, player)) {
                            continue;
                        }
                        lines.add(List.of(
                            new com.spunky.chromabridge.TooltipText.Segment("Slot: ", 0xAAAAAA),
                            new com.spunky.chromabridge.TooltipText.Segment(type.getTranslation().getString(), 0x5555FF)
                        ));
                        var trinket = TrinketsApi.getTrinket(stack.getItem());
                        var modifiers = trinket.getModifiers(stack, ref, player,
                            java.util.UUID.nameUUIDFromBytes((type.getGroup() + "/" + type.getName()).getBytes()));
                        if (!modifiers.isEmpty()) {
                            lines.add(List.of(new com.spunky.chromabridge.TooltipText.Segment("When Equipped:", 0xAAAAAA)));
                            lines.addAll(NativeChat.formatModifierEntries(modifiers.entries(), stack));
                        }
                        return;
                    }
                }
            });
        } catch (Throwable ignored) {
            if (ignored instanceof VirtualMachineError vme) {
                throw vme;
            }
        }
        return lines;
    }
}
