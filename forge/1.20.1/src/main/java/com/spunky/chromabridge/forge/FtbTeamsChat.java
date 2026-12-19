package com.spunky.chromabridge.forge;

import java.lang.reflect.Method;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

/**
 * Checks FTB Teams' server-side chat redirection toggle via cached reflection so redirected party chat is
 * never relayed to Discord even when FTB Teams cancels the chat event after ChromaBridge.
 */
final class FtbTeamsChat {
    private static final Object INIT_LOCK = new Object();
    private static volatile boolean resolved;
    private static volatile boolean unavailable;
    private static volatile Method apiMethod;
    private static volatile Method isManagerLoadedMethod;
    private static volatile Method getManagerMethod;
    private static volatile Method isChatRedirectedMethod;

    private FtbTeamsChat() {
    }

    static boolean isPlayerChatRedirected(Object serverPlayer) {
        if (!(serverPlayer instanceof ServerPlayer player) || unavailable) {
            return false;
        }
        if (!resolved && !resolve()) {
            return false;
        }
        try {
            Object api = apiMethod.invoke(null);
            if (api == null || !Boolean.TRUE.equals(isManagerLoadedMethod.invoke(api))) {
                return false;
            }
            Object manager = getManagerMethod.invoke(api);
            return manager != null && Boolean.TRUE.equals(isChatRedirectedMethod.invoke(manager, player));
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError vme) {
                throw vme;
            }
            return false;
        }
    }

    private static boolean resolve() {
        synchronized (INIT_LOCK) {
            if (resolved) {
                return !unavailable;
            }
            try {
                ModList mods = ModList.get();
                if (mods == null || !mods.isLoaded("ftbteams")) {
                    unavailable = true;
                    resolved = true;
                    return false;
                }
                Class<?> apiHolder = Class.forName(
                    "dev.ftb.mods.ftbteams.api.FTBTeamsAPI", false, FtbTeamsChat.class.getClassLoader());
                Method api = apiHolder.getMethod("api");
                Class<?> apiType = api.getReturnType();
                Method loaded = apiType.getMethod("isManagerLoaded");
                Method manager = apiType.getMethod("getManager");
                Class<?> managerType = manager.getReturnType();
                Method redirected = managerType.getMethod("isChatRedirected", ServerPlayer.class);

                apiMethod = api;
                isManagerLoadedMethod = loaded;
                getManagerMethod = manager;
                isChatRedirectedMethod = redirected;
                resolved = true;
                return true;
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError vme) {
                    throw vme;
                }
                unavailable = true;
                resolved = true;
                return false;
            }
        }
    }
}
