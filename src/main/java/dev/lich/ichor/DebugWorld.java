package dev.lich.ichor;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * {@code -Dichor.debug.world=<folder>}: opens a singleplayer world by itself as soon as the game loop runs,
 * creating it (creative with cheats, seed 1, default world type) if the save doesn't exist. For testing the
 * renderer in a world without anyone at the keyboard, also with the mod off ({@code -Dichor.enabled=false}),
 * to compare with OpenGL.
 *
 * <p>{@code -Dichor.debug.commands=<a>;<b>;...} (or {@code @<file>}, a command a line) then runs those, one
 * every half second from {@code ichor.debug.commandsAfter} seconds (default 5) after the player is in the
 * world: chat commands ({@code /tp ~ ~20 ~}, {@code /time set 18000}) as the player sends them, and on the client
 * {@code look <yaw> <pitch>} (turns the camera), {@code fly}, {@code land} (stops flying), {@code f3} (the debug screen), {@code screenshot} (as F2 does),
 * {@code resize <width> <height>} (the window, as dragging its border does), {@code fullscreen} (toggles it, as F11 does), {@code window} (logs its place, size and border), {@code maximize},
 * {@code fps} (logs the game's own frame counter, the line F3 starts with), {@code minimize} (the window, with Vulkan), {@code frameLimit <auto|focused|unfocused|idle|minimized>} (what
 * the frame limits take the window to be; focused and shown by default here),
 * {@code wait <seconds>}, {@code title} (leaves the world for the title screen) and {@code exit} (quits the game as its Quit button does). An empty line waits half a second; a
 * line starting with {@code #} is a comment and takes no time, and one starting with {@code 1.7.10:} or {@code 1.8.9:} runs on that version only.
 *
 * <p>{@code scene <name>} starts a scene: its screenshots are named {@code <name>-<n>.png} (n from 01), so a test run
 * can play several scenes in one launch of the game ({@code tools/compare.ps1} with several {@code -Scene}s) and tell
 * their shots apart. Every scene after the first first puts back what the scenes before it changed (the mod's
 * settings, F3, F5's camera, an open screen, the window's size) and leaves the world for a fresh one of its own,
 * {@code <folder>-<name>} (same seed), so each scene starts as it would in a launch of its own.
 *
 * <p>A thread of its own keeps the time; the work runs on the client thread, from the game's scheduled tasks at the
 * top of its loop. Reflection on the SRG names that 1.7.10 and 1.8.9 share, as the mod links against no game class.
 */
public final class DebugWorld {
    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final String FOLDER = System.getProperty("ichor.debug.world");
    private static final double COMMANDS_AFTER = Double.parseDouble(System.getProperty("ichor.debug.commandsAfter", "5"));
    private static final long INTERVAL_MILLIS = 500;

    /** The scene being played ({@code scene <name>}): it names the screenshots; null before the first. */
    private static volatile String scene;
    private static int shots;
    /** The mod's settings and the window's size when the commands started, put back between scenes. */
    private static java.util.Map<String, String> startOptions;
    private static int startWidth;
    private static int startHeight;

    private DebugWorld() {
    }

    /** Whether {@code -Dichor.debug.world} is set: the game is played by commands, not by someone at the window. */
    public static boolean active() {
        return FOLDER != null;
    }

    /** Starts the driver thread if {@code -Dichor.debug.world} is set. */
    static void start(ClassLoader loader) {
        if (FOLDER == null) {
            return;
        }
        String[] commands = commands(System.getProperty("ichor.debug.commands", ""));
        Thread thread = new Thread(() -> drive(loader, commands), "Ichor debug world");
        thread.setDaemon(true);
        thread.start();
    }

    /** {@code a;b;c}, or {@code @<file>} with one command per line. */
    private static String[] commands(String value) {
        if (value.startsWith("@")) {
            try {
                return java.nio.file.Files.readAllLines(java.nio.file.Path.of(value.substring(1))).toArray(new String[0]);
            } catch (java.io.IOException e) {
                LOG.warn("Ichor: can't read the debug commands {}", value, e);
                return new String[0];
            }
        }
        return value.isBlank() ? new String[0] : value.split(";");
    }

    private static void drive(ClassLoader loader, String[] commands) {
        try {
            // Leaves loading (and initializing) the Minecraft class to the game itself.
            Thread.sleep(3000);
            Object found = null;
            while (found == null) {
                Thread.sleep(250);
                found = minecraft(loader);
            }
            Object minecraft = found;
            schedule(minecraft, () -> open(minecraft, loader, FOLDER));
            while (field(minecraft, "field_71439_g") == null) { // thePlayer
                Thread.sleep(250);
            }
            Thread.sleep((long) (COMMANDS_AFTER * 1000));
            await(minecraft, () -> {
                startOptions = dev.lich.ichor.options.Options.snapshot();
                startWidth = (Integer) field(minecraft, "field_71443_c"); // displayWidth
                startHeight = (Integer) field(minecraft, "field_71440_d"); // displayHeight
            });
            for (String line : commands) {
                String text = line.trim();
                if (text.startsWith("#")) {
                    continue;
                }
                // "1.7.10: <command>" and "1.8.9: <command>" run on that version only.
                if (text.startsWith("1.7.10:") || text.startsWith("1.8.9:")) {
                    int colon = text.indexOf(':');
                    if (!text.substring(0, colon).equals(version(loader))) {
                        continue;
                    }
                    text = text.substring(colon + 1).trim();
                }
                String command = text;
                if (command.startsWith("wait ")) {
                    Thread.sleep((long) (Double.parseDouble(command.substring(5).trim()) * 1000));
                    continue;
                }
                if (command.startsWith("scene ")) {
                    String name = command.substring(6).trim();
                    LOG.info("Ichor: scene {}", name);
                    if (scene != null) {
                        afterFrame(() -> nextScene(minecraft, loader, FOLDER + "-" + name));
                        while (field(minecraft, "field_71439_g") == null) { // thePlayer
                            Thread.sleep(250);
                        }
                        Thread.sleep((long) (COMMANDS_AFTER * 1000));
                    }
                    scene = name;
                    shots = 0;
                    continue;
                }
                if (command.equals("title")) {
                    // Leaving the world waits for the connection to close, whose thread needs the lock the game's
                    // scheduled tasks run under: run it after a frame, as a new scene's world is opened.
                    afterFrame(() -> run(minecraft, command));
                } else if (!command.isEmpty()) {
                    schedule(minecraft, () -> run(minecraft, command));
                }
                Thread.sleep(INTERVAL_MILLIS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Ichor: the debug world stopped", e);
        }
    }

    /** The game's version: BlockPos came with 1.8. */
    private static String version(ClassLoader loader) {
        try {
            Class.forName("net.minecraft.util.BlockPos", false, loader);
            return "1.8.9";
        } catch (ClassNotFoundException e) {
            return "1.7.10";
        }
    }

    /** The game, once it exists and its loop can run tasks; null before. */
    private static Object minecraft(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> minecraftClass;
        try {
            minecraftClass = Class.forName("net.minecraft.client.Minecraft", false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        }
        Object minecraft = minecraftClass.getMethod("func_71410_x").invoke(null); // getMinecraft
        // The main menu (currentScreen) is up once startGame has finished.
        return minecraft != null && field(minecraft, "field_71462_r") != null ? minecraft : null;
    }

    /**
     * Quits the game as its Quit button does (Minecraft.shutdown: the loop ends after this frame, and the game
     * closes the world and the window). Not Runtime.halt, which Forge refuses from mods.
     */
    static void quit() {
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft", false, loader);
            Object minecraft = minecraftClass.getMethod("func_71410_x").invoke(null); // getMinecraft
            minecraftClass.getMethod("func_71400_g").invoke(minecraft); // shutdown
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Ichor: can't quit the game", e);
        }
    }

    private interface Task {
        void run() throws ReflectiveOperationException;
    }

    /** A task for the end of the next frame ({@link #frameEnded}). */
    private static final java.util.concurrent.atomic.AtomicReference<Runnable> AFTER_FRAME = new java.util.concurrent.atomic.AtomicReference<>();

    /**
     * After the game's {@code updateDisplay} (the game patches call this, {@code patch.Frames}): runs what
     * {@link #afterFrame} left, on the client thread but not among the game's scheduled tasks, which it runs holding
     * their queue's lock. Leaving a world waits for the connection to close on 1.8.9, and closing it schedules a task:
     * from a scheduled task, that never ends.
     */
    public static void frameEnded() {
        Runnable task = AFTER_FRAME.getAndSet(null);
        if (task != null) {
            task.run();
        }
    }

    /** Runs {@code task} at the end of the next frame ({@link #frameEnded}) and waits for it to have run. */
    private static void afterFrame(Task task) throws InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        AFTER_FRAME.set(() -> {
            try {
                task.run();
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.warn("Ichor: a debug task failed", e);
            } finally {
                done.countDown();
            }
        });
        done.await();
    }

    /** Runs {@code task} on the client thread and waits for it to have run. */
    private static void await(Object minecraft, Task task) throws ReflectiveOperationException, InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        schedule(minecraft, () -> {
            try {
                task.run();
            } finally {
                done.countDown();
            }
        });
        done.await();
    }

    /**
     * Puts back what the scene before changed and opens a fresh world for the next: the mod's settings, F3, F5's
     * camera, an open screen and the window's size as they were when the commands started; then leaves the world as
     * the pause menu's button does (WorldClient.sendQuittingDisconnectingPacket, Minecraft.loadWorld(null)).
     */
    private static void nextScene(Object minecraft, ClassLoader loader, String folder) throws ReflectiveOperationException {
        dev.lich.ichor.options.Options.restore(startOptions);
        Object settings = field(minecraft, "field_71474_y"); // gameSettings
        setField(settings, "field_74330_P", false); // showDebugInfo
        setField(settings, "field_74320_O", 0); // thirdPersonView
        Class<?> screen = Class.forName("net.minecraft.client.gui.GuiScreen", false, loader);
        minecraft.getClass().getMethod("func_147108_a", screen).invoke(minecraft, (Object) null); // displayGuiScreen
        if ((Integer) field(minecraft, "field_71443_c") != startWidth || (Integer) field(minecraft, "field_71440_d") != startHeight) {
            try {
                org.lwjgl.opengl.Display.setDisplayMode(new org.lwjgl.opengl.DisplayMode(startWidth, startHeight));
            } catch (org.lwjgl.LWJGLException e) {
                LOG.warn("Ichor: can't resize the window", e);
            }
        }
        Object world = field(minecraft, "field_71441_e"); // theWorld
        if (world != null) {
            world.getClass().getMethod("func_72882_A").invoke(world); // sendQuittingDisconnectingPacket
        }
        Class<?> worldClient = Class.forName("net.minecraft.client.multiplayer.WorldClient", false, loader);
        minecraft.getClass().getMethod("func_71403_a", worldClient).invoke(minecraft, (Object) null); // loadWorld
        open(minecraft, loader, folder);
    }

    /** Runs {@code task} on the client thread at the top of the game loop. */
    private static void schedule(Object minecraft, Task task) throws ReflectiveOperationException {
        Runnable runnable = () -> {
            try {
                task.run();
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.warn("Ichor: a debug task failed", e);
            }
        };
        minecraft.getClass().getMethod("func_152344_a", Runnable.class).invoke(minecraft, runnable); // addScheduledTask
    }

    private static void run(Object minecraft, String command) throws ReflectiveOperationException {
        Object player = field(minecraft, "field_71439_g"); // thePlayer
        String[] words = command.split("\\s+");
        if (player == null && !WITHOUT_PLAYER.contains(words[0])) {
            LOG.warn("Ichor: no player for the debug command {}", command);
            return;
        }
        LOG.info("Ichor: debug command {}", command);
        if (words[0].equals("look") && words.length == 3) {
            setField(player, "field_70177_z", Float.parseFloat(words[1])); // rotationYaw
            setField(player, "field_70125_A", Float.parseFloat(words[2])); // rotationPitch
            setField(player, "field_70126_B", Float.parseFloat(words[1])); // prevRotationYaw
            setField(player, "field_70127_C", Float.parseFloat(words[2])); // prevRotationPitch
        } else if (words[0].equals("screenshot")) {
            // ScreenShotHelper.saveScreenshot(mcDataDir, displayWidth, displayHeight, getFramebuffer()), as F2 does
            // In a scene, saveScreenshot(mcDataDir, "<scene>-<n>.png", ...): the name tells the scenes' shots apart.
            ClassLoader loader = minecraft.getClass().getClassLoader();
            Class<?> helper = Class.forName("net.minecraft.util.ScreenShotHelper", true, loader);
            Class<?> framebuffer = Class.forName("net.minecraft.client.shader.Framebuffer", false, loader);
            Object gameDir = field(minecraft, "field_71412_D");
            Object width = field(minecraft, "field_71443_c");
            Object height = field(minecraft, "field_71440_d");
            Object buffer = minecraft.getClass().getMethod("func_147110_a").invoke(minecraft);
            Object result = scene == null
                    ? helper.getMethod("func_148260_a", java.io.File.class, int.class, int.class, framebuffer).invoke(null, gameDir, width, height, buffer)
                    : helper.getMethod("func_148259_a", java.io.File.class, String.class, int.class, int.class, framebuffer)
                            .invoke(null, gameDir, String.format("%s-%02d.png", scene, ++shots), width, height, buffer);
            LOG.info("Ichor: screenshot: {}", result);
        } else if (words[0].equals("fly") || words[0].equals("land")) {
            Object capabilities = field(player, "field_71075_bZ"); // capabilities
            setField(capabilities, "field_75100_b", words[0].equals("fly")); // isFlying
        } else if (words[0].equals("resize") && words.length == 3) {
            // Lich's Display resizes the GLFW window, and the game picks it up from Display.wasResized as it would
            // a resize by the user.
            try {
                org.lwjgl.opengl.Display.setDisplayMode(new org.lwjgl.opengl.DisplayMode(Integer.parseInt(words[1]), Integer.parseInt(words[2])));
            } catch (org.lwjgl.LWJGLException e) {
                LOG.warn("Ichor: can't resize the window", e);
            }
        } else if (words[0].equals("video")) {
            // The game's video settings, as the options screen opens them (the mod shows its own in their place).
            ClassLoader loader = minecraft.getClass().getClassLoader();
            Class<?> screen = Class.forName("net.minecraft.client.gui.GuiScreen", false, loader);
            Class<?> settings = Class.forName("net.minecraft.client.settings.GameSettings", false, loader);
            Object video = Class.forName("net.minecraft.client.gui.GuiVideoSettings", true, loader)
                    .getConstructor(screen, settings).newInstance(null, field(minecraft, "field_71474_y"));
            minecraft.getClass().getMethod("func_147108_a", screen).invoke(minecraft, video); // displayGuiScreen
        } else if (words[0].equals("close")) {
            ClassLoader loader = minecraft.getClass().getClassLoader();
            Object open = field(minecraft, "field_71462_r"); // currentScreen
            Class<?> container = Class.forName("net.minecraft.client.gui.inventory.GuiContainer", false, loader);
            if (player != null && container.isInstance(open)) {
                // As Esc does: the server is told too (a chest it opened shuts).
                method(player.getClass(), "func_71053_j", 0).invoke(player); // closeScreen
            } else {
                Class<?> screen = Class.forName("net.minecraft.client.gui.GuiScreen", false, loader);
                minecraft.getClass().getMethod("func_147108_a", screen).invoke(minecraft, (Object) null); // displayGuiScreen
            }
        } else if (words[0].equals("use") && words.length == 4) {
            // A right click with an empty hand on the top of the block at x y z, through the player controller as the
            // game's (a chest opens on the server, and its screen here; "close" shuts both).
            ClassLoader loader = minecraft.getClass().getClassLoader();
            int x = Integer.parseInt(words[1]);
            int y = Integer.parseInt(words[2]);
            int z = Integer.parseInt(words[3]);
            Object controller = field(minecraft, "field_71442_b"); // playerController
            Object world = field(minecraft, "field_71441_e"); // theWorld
            Method click = null; // onPlayerRightClick: 1.7.10 func_78760_a, 1.8.9 func_178890_a
            for (Method m : controller.getClass().getMethods()) {
                if (m.getName().equals("func_78760_a") || m.getName().equals("func_178890_a")) {
                    click = m;
                }
            }
            if (click == null) {
                throw new NoSuchMethodException(controller.getClass().getName() + ".onPlayerRightClick");
            }
            Class<?> vec3 = Class.forName("net.minecraft.util.Vec3", false, loader);
            if (click.getParameterCount() == 8) {
                // 1.7.10: (player, world, item, x, y, z, side, hit)
                Object hit = vec3.getMethod("func_72443_a", double.class, double.class, double.class).invoke(null, x + 0.5, y + 1.0, z + 0.5);
                click.invoke(controller, player, world, null, x, y, z, 1, hit);
            } else {
                // 1.8.9: (player, world, item, pos, side, hit)
                Object pos = Class.forName("net.minecraft.util.BlockPos", false, loader).getConstructor(int.class, int.class, int.class)
                        .newInstance(x, y, z);
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object up = Enum.valueOf((Class) Class.forName("net.minecraft.util.EnumFacing", false, loader), "UP");
                Object hit = vec3.getConstructor(double.class, double.class, double.class).newInstance(x + 0.5, y + 1.0, z + 0.5);
                click.invoke(controller, player, world, null, pos, up, hit);
            }
        } else if (words[0].equals("click") && words.length >= 3) {
            // A click on the open screen at GUI coordinates (left button, or the given one), pressed and released.
            Object screen = field(minecraft, "field_71462_r"); // currentScreen
            int x = Integer.parseInt(words[1]);
            int y = Integer.parseInt(words[2]);
            int button = words.length > 3 ? Integer.parseInt(words[3]) : 0;
            if (screen != null) {
                method(screen.getClass(), "func_73864_a").invoke(screen, x, y, button); // mouseClicked
                method(screen.getClass(), "func_146286_b").invoke(screen, x, y, button); // mouseReleased / mouseMovedOrUp
            }
        } else if (words[0].equals("type") && words.length >= 2) {
            // Text typed into the open screen, a key at a time (the settings screen's search); "type <back>" is Backspace.
            Object screen = field(minecraft, "field_71462_r"); // currentScreen
            if (screen != null) {
                Method keyTyped = null; // keyTyped(char, int)
                for (Class<?> c = screen.getClass(); keyTyped == null && c != null; c = c.getSuperclass()) {
                    try {
                        keyTyped = c.getDeclaredMethod("func_73869_a", char.class, int.class);
                    } catch (NoSuchMethodException e) {
                        // a superclass may have it
                    }
                }
                if (keyTyped == null) {
                    throw new NoSuchMethodException(screen.getClass().getName() + ".func_73869_a");
                }
                keyTyped.setAccessible(true);
                String text = command.substring(command.indexOf(' ') + 1);
                if (text.equals("<back>")) {
                    keyTyped.invoke(screen, (char) 8, 14);
                } else {
                    for (char c : text.toCharArray()) {
                        keyTyped.invoke(screen, c, 0);
                    }
                }
            }
        } else if (words[0].equals("scroll") && words.length == 2) {
            // The mod's video settings by this many rows, as the mouse wheel does.
            Object screen = field(minecraft, "field_71462_r"); // currentScreen
            if (screen != null && screen.getClass().getName().startsWith("dev.lich.ichor.")) {
                screen.getClass().getMethod("scrollBy", int.class).invoke(screen, Integer.parseInt(words[1]));
            }
        } else if (words[0].equals("key") && words.length == 3) {
            // A key held (down) or let go (up), as the game sees key bindings: KeyBinding.setKeyBindState(code, down),
            // and a press counted (onTick) when it goes down, as for bindings the game asks isPressed (inventory, drop).
            Class<?> binding = Class.forName("net.minecraft.client.settings.KeyBinding", true, minecraft.getClass().getClassLoader());
            int code = Integer.parseInt(words[1]);
            binding.getMethod("func_74510_a", int.class, boolean.class).invoke(null, code, words[2].equals("down"));
            if (words[2].equals("down")) {
                binding.getMethod("func_74507_a", int.class).invoke(null, code);
            }
        } else if (words[0].equals("option") && words.length == 3) {
            dev.lich.ichor.options.Options.set(words[1], words[2]);
        } else if (words[0].equals("renderDistance") && words.length == 2) {
            // The game's Render Distance (renderDistanceChunks); RenderGlobal makes its sections anew on the next frame.
            setField(field(minecraft, "field_71474_y"), "field_151451_c", Integer.parseInt(words[1]));
            LOG.info("Ichor: render distance {} chunks", words[1]);
        } else if (words[0].equals("fps")) {
            // Minecraft.debug: "<fps> fps, <n> chunk updates", counted by the game, so the same with the mod off.
            LOG.info("Ichor: fps: {}", field(minecraft, "field_71426_K"));
            Object world = field(minecraft, "field_71441_e"); // theWorld
            if (world != null) {
                // getTotalWorldTime: the frame limits leave the ticks alone, so this goes on by 20 a second.
                LOG.info("Ichor: world time {}", world.getClass().getMethod("func_82737_E").invoke(world));
            }
        } else if (words[0].equals("repeat") && words.length > 3) {
            // "repeat <ni> <nj> <command>": the command sent once for each cell of an ni by nj grid, all in this tick,
            // with {i}, {j}, {n} (i * nj + j) and {<a>+i}, {<a>-j} and the like put in: walls of signs or item frames
            // without the 100 letters a chat message holds, or the /fill 1.7.10 doesn't have.
            int ni = Integer.parseInt(words[1]);
            int nj = Integer.parseInt(words[2]);
            String template = command.trim().split("\\s+", 4)[3];
            java.util.regex.Pattern cell = java.util.regex.Pattern.compile("\\{(?:(-?\\d+)([+-]))?([ijn])}");
            for (int i = 0; i < ni; i++) {
                for (int j = 0; j < nj; j++) {
                    int[] values = {i, j, i * nj + j};
                    String sent = cell.matcher(template).replaceAll(m -> {
                        int v = values["ijn".indexOf(m.group(3))];
                        return String.valueOf(m.group(1) == null ? v : Integer.parseInt(m.group(1)) + (m.group(2).equals("+") ? v : -v));
                    });
                    player.getClass().getMethod("func_71165_d", String.class).invoke(player, sent); // sendChatMessage
                }
            }
        } else if (words[0].equals("maps") && words.length == 2) {
            // Maps map_0 .. map_<n-1>, each with its own pattern of coloured squares and a border of one colour (a
            // neighbour's would show if it were sampled too far), for item frames holding filled maps with those damage
            // values. In the client's world and the server's: the server sends the colours of its own to the client,
            // and makes a map with a new number for one it doesn't know.
            ClassLoader loader = minecraft.getClass().getClassLoader();
            Class<?> data = Class.forName("net.minecraft.world.WorldSavedData", false, loader);
            Constructor<?> map = Class.forName("net.minecraft.world.storage.MapData", true, loader).getConstructor(String.class);
            Object server = minecraft.getClass().getMethod("func_71401_C").invoke(minecraft); // getIntegratedServer
            Object[] worlds = {field(minecraft, "field_71441_e"), ((Object[]) field(server, "field_71305_c"))[0]}; // theWorld, worldServers
            for (Object world : worlds) {
                Method set = world.getClass().getMethod("func_72823_a", String.class, data); // setItemData
                for (int n = 0; n < Integer.parseInt(words[1]); n++) {
                    Object made = map.newInstance("map_" + n);
                    byte[] colors = (byte[]) field(made, "field_76198_e"); // colors
                    for (int i = 0; i < colors.length; i++) {
                        int x = i % 128;
                        int y = i / 128;
                        boolean border = x == 0 || y == 0 || x == 127 || y == 127;
                        int color = 1 + (border ? n : n * 7 + x / 16 + 3 * (y / 16)) % 30;
                        colors[i] = (byte) (color * 4 + (border ? 2 : x / 4 + y / 4 & 3));
                    }
                    set.invoke(world, "map_" + n, made);
                }
            }
        } else if (words[0].equals("frameLimit") && words.length == 2) {
            // The window taken as focused (the debug world's default), unfocused, idle or minimized by the frame
            // limits (patch.FrameLimit), or as it is (auto).
            dev.lich.ichor.patch.FrameLimit.force(words[1]);
        } else if (words[0].equals("blockEntities")) {
            // The client world's block entities, by class: loadedTileEntityList.
            java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
            for (Object entity : (java.util.List<?>) field(field(minecraft, "field_71441_e"), "field_147482_g")) {
                kinds.merge(entity.getClass().getSimpleName(), 1, Integer::sum);
            }
            LOG.info("Ichor: block entities: {}", kinds);
        } else if (words[0].equals("culled")) {
            LOG.info("Ichor: entity culling: {}", dev.lich.ichor.patch.EntityCulling.describe());
        } else if (words[0].equals("fullscreen")) {
            minecraft.getClass().getMethod("func_71352_k").invoke(minecraft); // toggleFullscreen
        } else if (words[0].equals("window")) {
            // The window as GLFW has it, and the size the game draws at.
            long window = dev.lich.compat.lwjgl2.display.WindowState.handle();
            int[] x = new int[1];
            int[] y = new int[1];
            int[] w = new int[1];
            int[] h = new int[1];
            org.lwjgl.glfw.GLFW.glfwGetWindowPos(window, x, y);
            org.lwjgl.glfw.GLFW.glfwGetWindowSize(window, w, h);
            LOG.info("Ichor: window {}x{} at {},{}, border: {}, maximized: {}, focus: {}, on a monitor of its own: {}; the game draws {}x{}",
                    w[0], h[0], x[0], y[0],
                    org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(window, org.lwjgl.glfw.GLFW.GLFW_DECORATED) == org.lwjgl.glfw.GLFW.GLFW_TRUE,
                    org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(window, org.lwjgl.glfw.GLFW.GLFW_MAXIMIZED) == org.lwjgl.glfw.GLFW.GLFW_TRUE,
                    org.lwjgl.opengl.Display.isActive(), org.lwjgl.glfw.GLFW.glfwGetWindowMonitor(window) != 0,
                    field(minecraft, "field_71443_c"), field(minecraft, "field_71440_d"));
        } else if (words[0].equals("maximize")) {
            org.lwjgl.glfw.GLFW.glfwMaximizeWindow(dev.lich.compat.lwjgl2.display.WindowState.handle());
        } else if (words[0].equals("minimize")) {
            // Down to the taskbar (with Vulkan only), where the game draws on but doesn't swap. Not brought back up:
            // restoring the window would take the focus from whoever is using the desktop.
            if (Backend.window != 0) {
                org.lwjgl.glfw.GLFW.glfwIconifyWindow(Backend.window);
            }
        } else if (words[0].equals("title")) {
            // Leaves the world as the pause menu's button does and shows the title screen.
            ClassLoader loader = minecraft.getClass().getClassLoader();
            Object world = field(minecraft, "field_71441_e"); // theWorld
            if (world != null) {
                world.getClass().getMethod("func_72882_A").invoke(world); // sendQuittingDisconnectingPacket
            }
            Class<?> worldClient = Class.forName("net.minecraft.client.multiplayer.WorldClient", false, loader);
            minecraft.getClass().getMethod("func_71403_a", worldClient).invoke(minecraft, (Object) null); // loadWorld
            Class<?> screen = Class.forName("net.minecraft.client.gui.GuiScreen", false, loader);
            Object menu = Class.forName("net.minecraft.client.gui.GuiMainMenu", true, loader).getConstructor().newInstance();
            minecraft.getClass().getMethod("func_147108_a", screen).invoke(minecraft, menu); // displayGuiScreen
        } else if (words[0].equals("exit")) {
            LOG.info("Ichor: quitting (debug command)");
            quit();
        } else if (words[0].equals("trace")) {
            // Every draw of the next frame logged with its state, as -Dichor.debug.traceFrame does (Vulkan only).
            if (dev.lich.ichor.gl.GL.renderer != null) {
                dev.lich.ichor.gl.GL.renderer.traceNextFrame();
            }
        } else if (words[0].equals("f3")) {
            Object settings = field(minecraft, "field_71474_y"); // gameSettings
            setField(settings, "field_74330_P", !(Boolean) field(settings, "field_74330_P")); // showDebugInfo
        } else if (words[0].equals("view")) {
            // F5's camera: 0 first person, 1 behind the player, 2 in front.
            setField(field(minecraft, "field_71474_y"), "field_74320_O", Integer.parseInt(words[1])); // thirdPersonView
        } else {
            player.getClass().getMethod("func_71165_d", String.class).invoke(player, command); // sendChatMessage
        }
    }

    /** The commands that work without a player (on the title screen, after {@code title}). */
    private static final java.util.Set<String> WITHOUT_PLAYER = java.util.Set.of("screenshot", "resize", "video", "close",
            "click", "type", "scroll", "key", "option", "renderDistance", "fps", "frameLimit", "fullscreen", "window", "maximize", "minimize", "title", "exit", "f3", "view", "trace");

    private static java.lang.reflect.Field find(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException e) {
                // a superclass may have it
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    /** The method {@code name} with three int parameters, declared by {@code type} or a superclass. */
    private static Method method(Class<?> type, String name) throws NoSuchMethodException {
        return method(type, name, 3);
    }

    /** The method {@code name} with that many int parameters, declared by {@code type} or a superclass. */
    private static Method method(Class<?> type, String name, int ints) throws NoSuchMethodException {
        Class<?>[] parameters = new Class<?>[ints];
        java.util.Arrays.fill(parameters, int.class);
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException e) {
                // a superclass may have it
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        return find(owner.getClass(), name).get(owner);
    }

    private static void setField(Object owner, String name, Object value) throws ReflectiveOperationException {
        find(owner.getClass(), name).set(owner, value);
    }

    private static void open(Object minecraft, ClassLoader loader, String folder) throws ReflectiveOperationException {
        Class<?> worldType = Class.forName("net.minecraft.world.WorldType", false, loader);
        Object type = worldType.getMethod("func_77130_a", String.class).invoke(null, "default"); // parseWorldType
        Class<?> settingsClass = Class.forName("net.minecraft.world.WorldSettings", false, loader);
        Class<?> gameType = Class.forName("net.minecraft.world.WorldSettings$GameType", false, loader);
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object creative = Enum.valueOf((Class) gameType, "CREATIVE");
        Constructor<?> constructor = settingsClass.getConstructor(long.class, gameType, boolean.class, boolean.class, worldType);
        Object settings = constructor.newInstance(1L, creative, true, false, type);
        settingsClass.getMethod("func_77166_b").invoke(settings); // enableCommands
        Method launch = minecraft.getClass().getMethod("func_71371_a", String.class, String.class, settingsClass); // launchIntegratedServer
        LOG.info("Ichor: opening the debug world {}", folder);
        launch.invoke(minecraft, folder, folder, settings);
    }
}
