package com.spunky.chromabridge.fabric;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

final class TrinketLinks {
    private TrinketLinks() {
    }

    static List<NativeChat.EquippedStack> equipped(Player player) {
        if (player == null) {
            return List.of();
        }
        try {
            Class<?> apiClass = Class.forName("dev.emi.trinkets.api.TrinketsApi");
            Method getComponent = apiClass.getMethod("getTrinketComponent", net.minecraft.world.entity.LivingEntity.class);
            Optional<?> componentOpt = (Optional<?>) getComponent.invoke(null, player);
            if (componentOpt.isEmpty()) {
                return List.of();
            }
            Object component = componentOpt.get();
            List<NativeChat.EquippedStack> equipped = new ArrayList<>();
            BiConsumer<Object, ItemStack> consumer = (slot, stack) -> {
                if (stack != null && !stack.isEmpty()) {
                    try {
                        Object inventory = slot.getClass().getMethod("inventory").invoke(slot);
                        Object type = inventory.getClass().getMethod("getSlotType").invoke(inventory);
                        String group = String.valueOf(type.getClass().getMethod("getGroup").invoke(type));
                        String name = String.valueOf(type.getClass().getMethod("getName").invoke(type));
                        int index = ((Number) slot.getClass().getMethod("index").invoke(slot)).intValue();
                        equipped.add(new NativeChat.EquippedStack(stack,
                            "Trinkets Slot: " + group + "/" + name + "/" + (index + 1)));
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                    }
                }
            };
            component.getClass().getMethod("forEach", BiConsumer.class).invoke(component, consumer);
            return List.copyOf(equipped);
        } catch (ClassNotFoundException | NoClassDefFoundError ignored) {
            return List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return List.of();
        }
    }
}
