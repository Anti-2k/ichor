package dev.lich.ichor.options;

import dev.lich.ichor.patch.ShaderWorld;
import dev.lich.ichor.shaderpack.ShaderFiles;
import dev.lich.ichor.shaderpack.ShaderOption;
import dev.lich.ichor.shaderpack.ShaderPack;
import dev.lich.ichor.shaderpack.ShaderProperties;
import dev.lich.ichor.shaderpack.ShaderProperties.Entry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The shader pack screen: the packs in the game's {@code shaderpacks} folder in a sidebar, the first entry none, and
 * the chosen one's settings beside them, on the pages, in the columns and with the texts the pack gives them, its
 * profiles among them. As on the {@link SettingsScreen}, whose canvas it draws with, changes are staged until Apply or
 * until the screen closes, as each makes the pack load again, and typing searches. Names no game class.
 */
public final class ShaderScreen {
    /** The version's screen. */
    public interface Host {
        void done();

        /** The game's language, as {@code en_US}. */
        String language();
    }

    private static final Logger LOG = LogManager.getLogger("Ichor");
    private static final int PAD = 8;
    private static final int ROW = 18;
    /** A row a pack leaves empty, to set its settings apart. */
    private static final int GAP = 6;
    private static final int SPACE = 3;
    private static final int MIN_CELL = 100;
    private static final int BUTTON_W = 50;
    private static final int BUTTON_H = 16;
    private static final int SCROLLBAR = 3;
    private static final long TOOLTIP_DELAY = 500;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;
    private static final int DIM = 0xFF707070;
    private static final int CHANGED = 0xFFFFDD55;
    private static final int ACCENT = 0xFF94E4D3;
    private static final int RED = 0xFFFF7755;
    private static final int PANEL = 0x90000000;
    private static final int HOVER = 0xE0000000;

    /** A pack of the list: what {@link ShaderWorld#choose} takes, and what's shown. */
    private record Pack(String value, String label) {
    }

    /** An entry's place on the page, {@code y} within its content. */
    private record Cell(Entry entry, int x, int y, int width) {
    }

    private final SettingsScreen.Canvas canvas;
    private final Host host;
    private final List<Pack> packs = new ArrayList<>();
    private Pack selected;
    /** The selected pack, opened for its settings alone, and their values as its file has them. */
    private ShaderPack pack;
    private final Map<String, String> applied = new HashMap<>();
    private String problem;

    /** The pages open, the last one shown; empty on the main one. */
    private final Deque<String> pages = new ArrayDeque<>();
    private String search = "";
    private final List<Cell> cells = new ArrayList<>();
    private int content;
    private int scroll;
    private int packScroll;

    private int width;
    private int height;
    private int sideWidth;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;
    private Cell hovered;
    private long hoverStart;
    private Cell dragging;
    private boolean draggingBar;

    public ShaderScreen(SettingsScreen.Canvas canvas, Host host) {
        this.canvas = canvas;
        this.host = host;
        Path directory = ShaderWorld.directory();
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            LOG.warn("Ichor: can't make the folder {}: {}", directory, e.toString());
        }
        packs.add(new Pack("", "None"));
        for (String name : ShaderFiles.list(directory)) {
            packs.add(new Pack(name, name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name));
        }
        String chosen = ShaderWorld.chosen();
        Pack current = packs.stream().filter(p -> p.value.equals(chosen)).findFirst().orElse(null);
        if (current == null) {
            // One from elsewhere (a debug property), or one that's gone.
            current = new Pack(chosen, String.valueOf(Path.of(chosen).getFileName()));
            packs.add(current);
        }
        select(current);
    }

    private void select(Pack chosen) {
        close();
        selected = chosen;
        applied.clear();
        pages.clear();
        search = "";
        scroll = 0;
        problem = null;
        if (!chosen.value.isEmpty()) {
            try {
                pack = ShaderWorld.open(chosen.value);
                remember();
            } catch (IOException | RuntimeException e) {
                LOG.warn("Ichor: can't open the shader pack {}: {}", chosen.value, e.toString());
                problem = "This pack can't be read: " + e.getMessage();
            }
        }
        rebuild();
    }

    private void remember() {
        pack.options().forEach((name, option) -> applied.put(name, option.value()));
    }

    /** Lets go of the pack's file. */
    public void close() {
        if (pack != null) {
            try {
                pack.close();
            } catch (IOException e) {
                LOG.debug("Ichor: closing a shader pack", e);
            }
            pack = null;
        }
        // Nothing left to press or drag that asks the pack.
        rebuild();
    }

    /** Lays the screen out for a GUI of this size. */
    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        sideWidth = Math.clamp(width * 3 / 10, 90, 160);
        listX = sideWidth + PAD;
        listY = PAD + 14;
        listHeight = Math.max(ROW, height - PAD - BUTTON_H - PAD - listY);
        listWidth = Math.max(MIN_CELL, Math.min(width - listX - PAD - SCROLLBAR - 3, 480));
        rebuild();
    }

    private void rebuild() {
        cells.clear();
        content = 0;
        dragging = null;
        hovered = null;
        if (pack == null || width == 0) {
            return;
        }
        List<Entry> entries = new ArrayList<>();
        int wanted = 2;
        if (search.isEmpty()) {
            ShaderProperties.Screen page = pack.properties().screen(pages.isEmpty() ? "" : pages.getLast(), pages.isEmpty());
            if (page == null) {
                // A setting changed what pages there are.
                pages.clear();
                page = pack.properties().screen("", true);
            }
            entries.addAll(page.entries());
            wanted = page.columns();
        } else {
            String query = search.toLowerCase(Locale.ROOT);
            for (ShaderOption option : pack.options().values()) {
                if (option.visible() && (label(option).toLowerCase(Locale.ROOT).contains(query) || option.name.toLowerCase(Locale.ROOT).contains(query))) {
                    entries.add(new Entry.Option(option));
                }
            }
        }
        int columns = Math.clamp((listWidth + SPACE) / (MIN_CELL + SPACE), 1, wanted);
        int cell = (listWidth - (columns - 1) * SPACE) / columns;
        int y = 0;
        for (int at = 0; at < entries.size(); at += columns) {
            List<Entry> row = entries.subList(at, Math.min(entries.size(), at + columns));
            if (row.stream().allMatch(e -> e instanceof Entry.Empty)) {
                y += y > 0 ? GAP : 0;
                continue;
            }
            for (int i = 0; i < row.size(); i++) {
                if (!(row.get(i) instanceof Entry.Empty)) {
                    cells.add(new Cell(row.get(i), listX + i * (cell + SPACE), y, cell));
                }
            }
            y += ROW;
        }
        content = y;
        scrollTo(scroll);
    }

    private void scrollTo(int position) {
        scroll = Math.clamp(position, 0, Math.max(0, content - listHeight));
    }

    /** Scrolls the settings, or the packs when the mouse is over them, by {@code rows}. */
    public void scrollBy(int rows, int mouseX) {
        if (mouseX < sideWidth) {
            packScroll = Math.clamp(packScroll + rows, 0, Math.max(0, packs.size() - packRows()));
        } else {
            scrollTo(scroll + rows * ROW);
        }
    }

    private int packRows() {
        return Math.max(1, (height - listY - PAD - BUTTON_H - PAD) / ROW);
    }

    private boolean pending(ShaderOption option) {
        return !option.value().equals(applied.get(option.name));
    }

    private int pendingCount() {
        int count = selected.value.equals(ShaderWorld.chosen()) ? 0 : 1;
        if (pack != null) {
            for (ShaderOption option : pack.options().values()) {
                count += pending(option) ? 1 : 0;
            }
        }
        return count;
    }

    /** Draws the world with what's chosen from here on. */
    public void apply() {
        if (pendingCount() == 0) {
            return;
        }
        if (pack != null) {
            try {
                pack.saveSettings(ShaderWorld.path(selected.value).toAbsolutePath().getParent());
                remember();
            } catch (IOException e) {
                LOG.warn("Ichor: can't save the settings of the shader pack {}: {}", selected.value, e.toString());
            }
        }
        ShaderWorld.choose(selected.value);
    }

    // Input

    /** A typed key (LWJGL 2 code); false for one the screen leaves to the version's (Esc with nothing to go back from). */
    public boolean key(char character, int code) {
        if (code == 1) { // Esc
            if (!search.isEmpty()) {
                setSearch("");
            } else if (!pages.isEmpty()) {
                back();
            } else {
                return false;
            }
        } else if (code == 14) { // Backspace
            if (!search.isEmpty()) {
                setSearch(search.substring(0, search.length() - 1));
            }
        } else if (character >= ' ' && character != 127 && search.length() < 40 && pack != null) {
            setSearch(search + character);
        }
        return true;
    }

    private void setSearch(String text) {
        search = text;
        scroll = 0;
        rebuild();
    }

    private void back() {
        pages.removeLast();
        scroll = 0;
        rebuild();
    }

    /** {@code reset}: with Shift held, which puts a setting back to the pack's default, as in OptiFine. */
    public void press(int x, int y, int button, boolean reset) {
        for (Button b : Button.values()) {
            if (button == 0 && over(b, x, y) && enabled(b)) {
                canvas.click();
                press(b);
                return;
            }
        }
        if (x < sideWidth) {
            int at = y >= listY ? (y - listY) / ROW : -1;
            if (button == 0 && at >= 0 && at < packRows() && packScroll + at < packs.size()) {
                Pack chosen = packs.get(packScroll + at);
                canvas.click();
                if (chosen != selected) {
                    select(chosen);
                }
            }
            return;
        }
        if (button == 0 && y < listY && x >= listX && (!pages.isEmpty() || !search.isEmpty())) {
            canvas.click();
            if (search.isEmpty()) {
                back();
            } else {
                setSearch("");
            }
            return;
        }
        int barX = listX + listWidth + 3;
        if (content > listHeight && x >= barX - 1 && x < barX + SCROLLBAR + 1 && y >= listY && y < listY + listHeight) {
            draggingBar = true;
            drag(x, y);
            return;
        }
        Cell cell = cellAt(x, y);
        if (cell != null && (button == 0 || button == 1)) {
            press(cell, x, y, button == 1, reset);
        }
    }

    private void press(Cell cell, int x, int y, boolean previous, boolean reset) {
        switch (cell.entry) {
            case Entry.Link link -> {
                if (previous) {
                    return;
                }
                pages.add(link.screen());
                scroll = 0;
                rebuild();
            }
            case Entry.ProfileChoice ignored -> {
                List<ShaderProperties.Profile> profiles = pack.properties().profiles;
                if (profiles.isEmpty()) {
                    return;
                }
                ShaderProperties.Profile now = pack.properties().profile();
                int at = now == null ? previous ? 0 : -1 : profiles.indexOf(now);
                pack.apply(profiles.get(Math.floorMod(at + (previous ? -1 : 1), profiles.size())));
                changed();
            }
            case Entry.Option o -> {
                ShaderOption option = o.option();
                if (!option.enabled()) {
                    return;
                }
                if (reset) {
                    option.reset();
                } else if (slider(option)) {
                    if (!previous) {
                        dragging = cell;
                        drag(x, y);
                    }
                    return;
                } else {
                    option.cycle(previous ? -1 : 1);
                }
                changed();
            }
            case Entry.Empty ignored -> {
                return;
            }
        }
        canvas.click();
    }

    public void drag(int x, int y) {
        if (dragging != null && dragging.entry instanceof Entry.Option o) {
            List<String> values = o.option().values;
            float fraction = (x - dragging.x - 3) / (float) Math.max(1, dragging.width - 6);
            o.option().set(values.get(Math.clamp(Math.round(fraction * (values.size() - 1)), 0, values.size() - 1)));
        } else if (draggingBar) {
            int thumb = thumbHeight();
            float fraction = (y - thumb / 2F - listY) / Math.max(1, listHeight - thumb);
            scrollTo(Math.round(fraction * (content - listHeight)));
        }
    }

    public void release() {
        if (dragging != null) {
            changed();
        }
        draggingBar = false;
    }

    /** The pack's pages may depend on its settings. */
    private void changed() {
        try {
            pack.update();
        } catch (IOException e) {
            problem = "This pack can't be read: " + e.getMessage();
        }
        rebuild();
    }

    private Cell cellAt(int x, int y) {
        if (y < listY || y >= listY + listHeight) {
            return null;
        }
        int at = y - listY + scroll;
        for (Cell cell : cells) {
            if (x >= cell.x && x < cell.x + cell.width && at >= cell.y && at < cell.y + ROW - 1) {
                return cell;
            }
        }
        return null;
    }

    private int thumbHeight() {
        return Math.max(12, listHeight * listHeight / Math.max(1, content));
    }

    // The buttons

    private enum Button {
        FOLDER("Open Folder"), RESET("Reset"), UNDO("Undo"), APPLY("Apply"), DONE("Done");

        final String label;

        Button(String label) {
            this.label = label;
        }
    }

    private int buttonX(Button b) {
        return b == Button.FOLDER ? 6 : width - PAD - (Button.values().length - b.ordinal()) * (BUTTON_W + 4) + 4;
    }

    private int buttonWidth(Button b) {
        return b == Button.FOLDER ? sideWidth - 12 : BUTTON_W;
    }

    private boolean over(Button b, int x, int y) {
        int top = height - PAD - BUTTON_H;
        return x >= buttonX(b) && x < buttonX(b) + buttonWidth(b) && y >= top && y < top + BUTTON_H;
    }

    private boolean enabled(Button b) {
        return switch (b) {
            case FOLDER, DONE -> true;
            case RESET -> pack != null && pack.options().values().stream().anyMatch(o -> o.enabled() && o.changed());
            case UNDO, APPLY -> pendingCount() > 0;
        };
    }

    private void press(Button b) {
        switch (b) {
            case FOLDER -> openFolder();
            case RESET -> {
                pack.options().values().stream().filter(ShaderOption::enabled).forEach(ShaderOption::reset);
                changed();
            }
            case UNDO -> {
                String chosen = ShaderWorld.chosen();
                packs.stream().filter(p -> p.value.equals(chosen)).findFirst().ifPresent(this::select);
            }
            case APPLY -> apply();
            case DONE -> host.done();
        }
    }

    private static void openFolder() {
        String folder = ShaderWorld.directory().toAbsolutePath().normalize().toString();
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        try {
            new ProcessBuilder(windows ? "explorer.exe" : "xdg-open", folder).start();
        } catch (IOException e) {
            LOG.warn("Ichor: can't open the folder {}: {}", folder, e.toString());
        }
    }

    // Texts

    private String text(String key, String fallback) {
        return pack.translate(host.language(), key, fallback);
    }

    private String label(ShaderOption option) {
        return text("option." + option.name, option.name);
    }

    private String label(Entry entry) {
        return switch (entry) {
            case Entry.Option o -> label(o.option());
            case Entry.Link link -> text("screen." + link.screen(), link.screen());
            case Entry.ProfileChoice ignored -> text("profile", "Profile");
            case Entry.Empty ignored -> "";
        };
    }

    private String value(Entry entry) {
        return switch (entry) {
            case Entry.Option o -> {
                ShaderOption option = o.option();
                String value = option.value();
                String shown = text("value." + option.name + "." + value, null);
                if (shown == null) {
                    shown = isSwitch(option) ? value.equals("true") ? "ON" : "OFF" : value;
                }
                yield text("prefix." + option.name, "") + shown + text("suffix." + option.name, "");
            }
            case Entry.Link ignored -> ">";
            case Entry.ProfileChoice ignored -> {
                ShaderProperties.Profile now = pack.properties().profile();
                yield now == null ? "Custom" : text("profile." + now.name(), now.name());
            }
            case Entry.Empty ignored -> "";
        };
    }

    private String comment(Entry entry) {
        return switch (entry) {
            case Entry.Option o -> text("option." + o.option().name + ".comment", o.option().description());
            case Entry.Link link -> text("screen." + link.screen() + ".comment", "");
            case Entry.ProfileChoice ignored -> text("profile.comment", "");
            case Entry.Empty ignored -> "";
        };
    }

    private static boolean isSwitch(ShaderOption option) {
        return option.values.equals(List.of("false", "true"));
    }

    private boolean slider(ShaderOption option) {
        return pack.properties().sliders.contains(option.name) && option.values.size() > 1;
    }

    // Drawing

    public void draw(int mouseX, int mouseY) {
        drawPacks(mouseX, mouseY);
        String title = !search.isEmpty() ? "< Search: " + search
                : pages.isEmpty() ? selected.value.isEmpty() ? "Shader Packs" : selected.label
                : "< " + text("screen." + pages.getLast(), pages.getLast());
        boolean overTitle = title.startsWith("<") && mouseX >= listX && mouseY < listY;
        canvas.text(canvas.trim(title, width - listX - PAD), listX, PAD, overTitle ? ACCENT : WHITE);
        drawCells(mouseX, mouseY);
        drawButtons(mouseX, mouseY);
        Cell over = dragging != null ? null : cellAt(mouseX, mouseY);
        if (over != hovered) {
            hovered = over;
            hoverStart = System.currentTimeMillis();
        }
        if (over != null && System.currentTimeMillis() - hoverStart >= TOOLTIP_DELAY) {
            drawTooltip(over, mouseX, mouseY);
        }
    }

    private void drawPacks(int mouseX, int mouseY) {
        canvas.fill(0, 0, sideWidth, height, PANEL);
        canvas.text("Packs", 8, PAD, WHITE);
        String chosen = ShaderWorld.chosen();
        for (int i = 0; i < packRows() && packScroll + i < packs.size(); i++) {
            Pack p = packs.get(packScroll + i);
            int y = listY + i * ROW;
            boolean over = mouseX < sideWidth && mouseY >= y && mouseY < y + ROW;
            if (p == selected) {
                canvas.fill(0, y, sideWidth, y + ROW, HOVER);
                canvas.fill(0, y, 2, y + ROW, ACCENT);
            } else if (over) {
                canvas.fill(0, y, sideWidth, y + ROW, 0x60000000);
            }
            boolean staged = p == selected && !p.value.equals(chosen);
            canvas.text(canvas.trim(p.label, sideWidth - 14), 8, y + 5, staged ? CHANGED : p == selected || over ? WHITE : GREY);
        }
    }

    private void drawCells(int mouseX, int mouseY) {
        String message = problem != null ? problem : ShaderWorld.problem() != null && selected.value.equals(ShaderWorld.chosen())
                ? "This pack can't be used, the world is drawn without it: " + ShaderWorld.problem() : null;
        if (message == null && cells.isEmpty()) {
            message = selected.value.isEmpty() ? packs.size() > 1 ? "The world is drawn without a shader pack. Choose one on the left."
                    : "Put shader packs (zip files) into the shaderpacks folder, then open this screen again."
                    : search.isEmpty() ? "This pack has no settings." : "No setting matches \"" + search + "\"";
        }
        if (!ShaderWorld.possible()) {
            message = "Shader packs need the mod's Vulkan renderer, which is off.";
        }
        int top = listY;
        if (message != null) {
            for (String line : canvas.wrap(message, listWidth)) {
                canvas.text(line, listX + 2, top + 5, problem != null || ShaderWorld.problem() != null ? RED : GREY);
                top += 10;
            }
            if (!cells.isEmpty()) {
                // Over the settings, which are still there to be changed.
                return;
            }
        }
        canvas.clip(listX, listY, listWidth, listHeight);
        Cell over = cellAt(mouseX, mouseY);
        for (Cell cell : cells) {
            int y = listY + cell.y - scroll;
            if (y + ROW > listY && y < listY + listHeight) {
                draw(cell, y, cell == over || cell == dragging);
            }
        }
        canvas.unclip();
        if (content > listHeight) {
            int barX = listX + listWidth + 3;
            int thumb = thumbHeight();
            int thumbY = listY + (listHeight - thumb) * scroll / (content - listHeight);
            canvas.fill(barX, listY, barX + SCROLLBAR, listY + listHeight, 0x60000000);
            canvas.fill(barX, thumbY, barX + SCROLLBAR, thumbY + thumb, draggingBar ? WHITE : 0xFFA0A0A0);
        }
    }

    private void draw(Cell cell, int y, boolean hot) {
        canvas.fill(cell.x, y, cell.x + cell.width, y + ROW - 1, hot ? HOVER : PANEL);
        int labelColor = WHITE;
        int valueColor = WHITE;
        if (cell.entry instanceof Entry.Option o) {
            ShaderOption option = o.option();
            labelColor = !option.enabled() ? DIM : pending(option) ? CHANGED : WHITE;
            valueColor = !option.enabled() ? DIM : isSwitch(option) ? option.value().equals("true") ? 0xFF55FF55 : RED : option.changed() ? ACCENT : WHITE;
            if (slider(option)) {
                int room = cell.width - 6;
                int knob = cell.x + 2 + (room - 1) * option.values.indexOf(option.value()) / (option.values.size() - 1);
                canvas.fill(cell.x + 3, y + ROW - 4, cell.x + 3 + room, y + ROW - 3, 0xFF606060);
                canvas.fill(knob, y + ROW - 6, knob + 3, y + ROW - 1, hot ? WHITE : 0xFFD0D0D0);
            }
        } else if (cell.entry instanceof Entry.ProfileChoice) {
            valueColor = ACCENT;
        }
        String value = canvas.trim(value(cell.entry), cell.width * 2 / 3);
        int valueWidth = canvas.width(value);
        canvas.text(value, cell.x + cell.width - 5 - valueWidth, y + 4, valueColor);
        canvas.text(canvas.trim(label(cell.entry), Math.max(10, cell.width - valueWidth - 14)), cell.x + 5, y + 4, labelColor);
    }

    private void drawButtons(int mouseX, int mouseY) {
        int pending = pendingCount();
        if (pending > 0) {
            String text = pending == 1 ? "1 change" : pending + " changes";
            int x = buttonX(Button.RESET) - 8 - canvas.width(text);
            if (x > listX) {
                canvas.text(text, x, height - PAD - BUTTON_H + 4, CHANGED);
            }
        }
        for (Button b : Button.values()) {
            int x = buttonX(b);
            int y = height - PAD - BUTTON_H;
            int w = buttonWidth(b);
            boolean enabled = enabled(b);
            boolean over = enabled && over(b, mouseX, mouseY);
            canvas.fill(x, y, x + w, y + BUTTON_H, over ? 0xE0303030 : HOVER);
            if (over) {
                canvas.fill(x, y + BUTTON_H - 1, x + w, y + BUTTON_H, ACCENT);
            }
            canvas.text(b.label, x + (w - canvas.width(b.label)) / 2, y + 4, enabled ? WHITE : DIM);
        }
    }

    private void drawTooltip(Cell cell, int mouseX, int mouseY) {
        int w = Math.min(220, width - 2 * PAD);
        List<String> lines = new ArrayList<>(canvas.wrap(label(cell.entry), w));
        int names = lines.size();
        String comment = comment(cell.entry);
        if (comment != null && !comment.isEmpty()) {
            lines.addAll(canvas.wrap(comment, w));
        }
        if (cell.entry instanceof Entry.Option o) {
            if (!o.option().enabled()) {
                lines.addAll(canvas.wrap("The pack gives it different defaults in different files, so it can't be changed.", w));
            } else if (o.option().changed()) {
                lines.addAll(canvas.wrap("Shift-click: back to the pack's default", w));
            }
        }
        if (lines.isEmpty()) {
            lines = Collections.singletonList(label(cell.entry));
        }
        int h = lines.size() * 10;
        int x = Math.min(mouseX + 12, width - w - PAD);
        int y = Math.clamp(mouseY + 12, PAD, Math.max(PAD, height - h - PAD));
        canvas.fill(x - 4, y - 4, x + w + 4, y + h + 2, 0xF0000000);
        for (int i = 0; i < lines.size(); i++) {
            canvas.text(lines.get(i), x, y + i * 10, i < names ? WHITE : 0xFFBBBBBB);
        }
    }
}
