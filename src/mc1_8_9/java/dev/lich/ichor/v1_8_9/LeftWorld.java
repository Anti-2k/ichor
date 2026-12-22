package dev.lich.ichor.v1_8_9;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.INetHandler;

import java.lang.ref.WeakReference;

/**
 * Packets that arrived just before the player left a world: the game has them queued for its own thread, and handles
 * them after it has let go of the world, each a NullPointerException in the log ("Error executing task"). They're
 * dropped instead.
 */
public final class LeftWorld {
    /** The connection of the world left last. */
    private static volatile WeakReference<INetHandler> left = new WeakReference<>(null);

    private LeftWorld() {
    }

    public static void left(NetHandlerPlayClient handler) {
        left = new WeakReference<>(handler);
    }

    /** The handling of a packet, to be queued. */
    public static Runnable unlessLeft(Runnable task, INetHandler handler) {
        return handler instanceof NetHandlerPlayClient ? () -> {
            if (left.get() != handler) {
                task.run();
            }
        } : task;
    }
}
