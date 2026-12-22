package dev.lich.ichor;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Where calls to OpenGL functions the renderer doesn't have end up (see {@link GlRedirect}): logged once each. */
public final class Unsupported {
    static final Logger LOG = LogManager.getLogger("Ichor");
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    private Unsupported() {
    }

    public static void call(String function) {
        if (SEEN.add(function)) {
            if (Config.TRACE_UNSUPPORTED) {
                LOG.warn("Ichor: the game called {}, which isn't drawn with Vulkan; it does nothing", function, new Throwable("called from"));
            } else {
                LOG.warn("Ichor: the game called {}, which isn't drawn with Vulkan; it does nothing", function);
            }
        }
    }
}
