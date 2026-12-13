package com.spunky.chromabridge.forge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

/** Optional Curios access; all Curios API types are resolved only when the mod is loaded. */
final class CuriosItems {
    record Equipped(ItemStack stack, String slot, int index, boolean cosmetic) { }

    private static final String MOD_ID = "curios";

    private CuriosItems() {
    }

    static boolean loaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(MOD_ID);
    }

    static List<Equipped> equipped(Player player) {
        if (player == null || !loaded()) {
            return List.of();
        }
        LivingEntity livingEntity = player;
        List<Equipped> equipped = new ArrayList<>();
        try {
            ClassLoader loader = CuriosItems.class.getClassLoader();
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi", false, loader);
            Class<?> curiosHelper = Class.forName("top.theillusivec4.curios.api.type.util.ICuriosHelper", false, loader);
            Object helper = curiosApi.getMethod("getCuriosHelper").invoke(null);
            Object optional = curiosHelper.getMethod("getCuriosHandler", LivingEntity.class)
                .invoke(helper, livingEntity);
            Class<?> lazyOptional = Class.forName("net.minecraftforge.common.util.LazyOptional", false, loader);
            Method ifPresent = lazyOptional.getMethod("ifPresent", Consumer.class);
            ifPresent.invoke(optional, (Consumer<Object>) handler -> collect(handler, loader, equipped));
        } catch (Throwable failure) {
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Curios slots unavailable; continuing with ordinary inventory candidates");
            return List.of();
        }
        return List.copyOf(equipped);
    }

    static Equipped findEquipped(Player player, ItemStack target) {
        if (target == null || target.isEmpty()) {
            return null;
        }
        List<Equipped> matches = new ArrayList<>();
        for (Equipped equipped : equipped(player)) {
            if (equipped.stack() == target) {
                return equipped;
            }
            if (ItemStack.matches(equipped.stack(), target)) {
                matches.add(equipped);
            }
        }
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static void collect(Object handler, ClassLoader loader, List<Equipped> out) {
        try {
            Class<?> handlerType = Class.forName(
                "top.theillusivec4.curios.api.type.capability.ICuriosItemHandler", false, loader);
            Class<?> slotHandlerType = Class.forName(
                "top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler", false, loader);
            Class<?> stackHandlerType = Class.forName(
                "top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler", false, loader);
            Object value = handlerType.getMethod("getCurios").invoke(handler);
            if (!(value instanceof Map<?, ?> slots)) {
                return;
            }
            for (Map.Entry<?, ?> entry : slots.entrySet()) {
                if (!(entry.getKey() instanceof String slot)) {
                    continue;
                }
                Object stacksHandler = entry.getValue();
                collectStacks(slotHandlerType.getMethod("getStacks").invoke(stacksHandler), slot, false,
                    stackHandlerType, out);
                collectStacks(slotHandlerType.getMethod("getCosmeticStacks").invoke(stacksHandler), slot, true,
                    stackHandlerType, out);
            }
        } catch (Throwable failure) {
            out.clear();
            System.getLogger("ChromaBridge").log(System.Logger.Level.DEBUG,
                "Could not read Curios slot contents; continuing without Curios candidates");
        }
    }

    private static void collectStacks(Object stacks, String slot, boolean cosmetic, Class<?> stackHandlerType,
                                      List<Equipped> out) throws ReflectiveOperationException {
        int size = ((Number) stackHandlerType.getMethod("getSlots").invoke(stacks)).intValue();
        Method getStack = stackHandlerType.getMethod("getStackInSlot", int.class);
        for (int index = 0; index < size; index++) {
            Object stack = getStack.invoke(stacks, index);
            if (stack instanceof ItemStack itemStack && !itemStack.isEmpty()) {
                out.add(new Equipped(itemStack, slot, index, cosmetic));
            }
        }
    }
}
