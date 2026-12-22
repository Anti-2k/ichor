package dev.lich.ichor.options;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * The video settings screen's layout and behaviour, in the manner of Reese's Sodium Options: the tabs ({@link Options#TABS})
 * in a sidebar under a search field, the chosen tab's settings (or every setting the search finds) in a scrolling list
 * of rows, a panel with what the setting under the mouse does and costs (a tooltip by the mouse when the screen is too
 * narrow for it), and Undo, Apply and Done. Changes are staged until applied ({@link Setting}); closing the screen
 * applies them. Each version's screen draws it through a {@link Canvas} and passes it the mouse and the keys: this
 * class names no game class.
 */
public final class SettingsScreen {
    /** What the screen draws with: the game's rectangles, font, scissor and click sound. GUI coordinates. */
    public interface Canvas {
        void fill(int x0, int y0, int x1, int y1, int argb);

        void text(String text, int x, int y, int argb);

        int width(String text);

        String trim(String text, int width);

        List<String> wrap(String text, int width);

        /** Draws only inside this rectangle until {@link #unclip()}. */
        void clip(int x, int y, int width, int height);

        void unclip();

        void click();
    }

    /** The version's screen: what Done does, and what has to follow an Apply (the GUI scale may have changed). */
    public interface Host {
        void done();

        void applied();

        /** Opens the {@link ShaderScreen}. */
        void shaderPacks();
    }

    private static final int PAD = 8;
    private static final int ROW = 18;
    private static final int GAP = 5;
    private static final int TAB = 16;
    private static final int SEARCH = 14;
    private static final int BUTTON_W = 50;
    private static final int BUTTON_H = 16;
    private static final int SLIDER = 60;
    private static final int SCROLLBAR = 3;
    private static final long TOOLTIP_DELAY = 500;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;
    private static final int DIM = 0xFF707070;
    private static final int CHANGED = 0xFFFFDD55;
    private static final int ACCENT = 0xFF94E4D3;
    private static final int PANEL = 0x90000000;
    private static final int HOVER = 0xE0000000;

    private record Group(String title, List<Setting> settings) {
    }

    private record Tab(String title, List<Group> groups) {
    }

    /** A row of the list: a setting, or a heading (a group's, or a tab's name over search results); {@code y} in the list's content. */
    private record Row(Setting setting, String heading, int y) {
    }

    /** A line of the description, in its colour. */
    private record Line(String text, int color) {
    }

    private final Canvas canvas;
    private final Host host;
    private final List<Tab> tabs = new ArrayList<>();
    private final Set<Setting> all = new LinkedHashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private int tab;
    private String search = "";

    private int width;
    private int height;
    private int sideWidth;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;
    private int panelX;
    private int panelWidth;
    private int content;
    private int scroll;

    private Setting hovered;
    private Setting described;
    private long hoverStart;
    private Setting dragging;
    private boolean draggingBar;
    private int barGrab;
    private final long opened = System.currentTimeMillis();

    /**
     * {@code game} makes the row of one of the game's options by its {@code GameSettings.Options} name, or gives
     * {@code null} when the running version doesn't have it. {@code hidden}: the mod's options that do nothing on it.
     */
    public SettingsScreen(List<Page> pages, Set<Option> hidden, Function<String, Setting> game, Canvas canvas, Host host) {
        this.canvas = canvas;
        this.host = host;
        for (Page page : pages) {
            List<Group> groups = new ArrayList<>();
            for (Page.Group entries : page.groups) {
                List<Setting> group = new ArrayList<>();
                for (Object entry : entries.entries()) {
                    Setting setting = entry instanceof Option option ? hidden.contains(option) ? null : option
                            : entry instanceof Page.Vanilla vanilla ? game.apply(vanilla.name()) : null;
                    if (setting != null) {
                        setting.discard();
                        group.add(setting);
                        all.add(setting);
                    }
                }
                if (!group.isEmpty()) {
                    groups.add(new Group(entries.title(), group));
                }
            }
            tabs.add(new Tab(page.title, groups));
        }
        rebuild();
    }

    /** Lays the screen out for a GUI of this size. */
    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        sideWidth = Math.clamp(width / 5, 96, 120);
        listX = sideWidth + PAD;
        listY = PAD + 14;
        listHeight = Math.max(ROW, height - PAD - BUTTON_H - PAD - listY);
        int room = width - listX - PAD - SCROLLBAR - 3;
        if (room >= 340) {
            listWidth = Math.clamp(room - 150, 190, 250);
            panelX = listX + listWidth + SCROLLBAR + 3 + PAD + 4;
            panelWidth = Math.min(220, width - panelX - PAD - 4);
        } else {
            listWidth = Math.min(room, 260);
            panelWidth = 0;
        }
        scrollTo(scroll);
    }

    private void rebuild() {
        rows.clear();
        int y = 0;
        if (search.isEmpty()) {
            for (Group group : tabs.get(tab).groups) {
                y += y > 0 ? GAP : 0;
                rows.add(new Row(null, group.title, y));
                y += ROW - 4;
                for (Setting setting : group.settings) {
                    rows.add(new Row(setting, null, y));
                    y += ROW;
                }
            }
        } else {
            String query = search.toLowerCase(Locale.ROOT);
            for (Tab t : tabs) {
                List<Setting> byName = new ArrayList<>();
                List<Setting> byText = new ArrayList<>();
                for (Group group : t.groups) {
                    for (Setting setting : group.settings) {
                        if (setting.label().toLowerCase(Locale.ROOT).contains(query)) {
                            byName.add(setting);
                        } else if (setting.tooltip() != null && setting.tooltip().toLowerCase(Locale.ROOT).contains(query)) {
                            byText.add(setting);
                        }
                    }
                }
                if (byName.isEmpty() && byText.isEmpty()) {
                    continue;
                }
                y += y > 0 ? GAP : 0;
                rows.add(new Row(null, t.title, y));
                y += ROW - 4;
                byName.addAll(byText);
                for (Setting setting : byName) {
                    rows.add(new Row(setting, null, y));
                    y += ROW;
                }
            }
        }
        content = y;
        scrollTo(scroll);
    }

    private void scrollTo(int position) {
        scroll = Math.clamp(position, 0, Math.max(0, content - listHeight));
    }

    /** Scrolls the list by {@code rows} rows (the mouse wheel, the {@code scroll} debug command). */
    public void scrollBy(int rows) {
        scrollTo(scroll + rows * ROW);
    }

    /** How many settings have a staged change. */
    private int pendingCount() {
        int count = 0;
        for (Setting setting : all) {
            count += setting.pending() ? 1 : 0;
        }
        return count;
    }

    /** Applies every staged change, the game's options first (as the mod's "Default" values follow them). */
    public void applyAll() {
        boolean any = false;
        for (boolean game : new boolean[] {true, false}) {
            for (Setting setting : all) {
                if (setting.pending() && (setting instanceof GameSetting) == game) {
                    setting.apply();
                    any = true;
                }
            }
        }
        if (any) {
            Options.save();
        }
    }

    private void discardAll() {
        for (Setting setting : all) {
            setting.discard();
        }
    }

    // Input

    /** A typed key (LWJGL 2 code); false for one the screen leaves to the version's (Esc with an empty search). */
    public boolean key(char character, int code) {
        if (code == 1) { // Esc
            if (search.isEmpty()) {
                return false;
            }
            setSearch("");
        } else if (code == 14) { // Backspace
            if (!search.isEmpty()) {
                setSearch(search.substring(0, search.length() - 1));
            }
        } else if (character >= ' ' && character != 127 && search.length() < 40) {
            setSearch(search + character);
        }
        return true;
    }

    private void setSearch(String text) {
        search = text;
        scroll = 0;
        rebuild();
    }

    public void press(int x, int y, int button) {
        // The tabs.
        int tabsY = PAD + SEARCH + 6;
        if (x < sideWidth && y >= tabsY && y < tabsY + tabs.size() * TAB && button == 0) {
            tab = (y - tabsY) / TAB;
            search = "";
            scroll = 0;
            rebuild();
            canvas.click();
            return;
        }
        if (x < sideWidth && y >= shadersY() && y < shadersY() + TAB && button == 0) {
            canvas.click();
            host.shaderPacks();
            return;
        }
        // The buttons.
        for (int i = 0; i < 3; i++) {
            int bx = buttonX(i);
            int by = height - PAD - BUTTON_H;
            if (button == 0 && x >= bx && x < bx + BUTTON_W && y >= by && y < by + BUTTON_H && buttonEnabled(i)) {
                canvas.click();
                switch (i) {
                    case 0 -> discardAll();
                    case 1 -> {
                        applyAll();
                        host.applied();
                    }
                    default -> host.done();
                }
                return;
            }
        }
        // The scroll bar.
        int barX = listX + listWidth + 3;
        if (content > listHeight && x >= barX - 1 && x < barX + SCROLLBAR + 1 && y >= listY && y < listY + listHeight) {
            int thumb = thumbHeight();
            int thumbY = thumbY(thumb);
            barGrab = y >= thumbY && y < thumbY + thumb ? y - thumbY : thumb / 2;
            draggingBar = true;
            drag(x, y);
            return;
        }
        // The rows.
        Row row = rowAt(x, y);
        if (row == null || row.setting == null) {
            return;
        }
        Setting setting = row.setting;
        described = setting;
        if (setting.slider()) {
            if (button == 0 && x >= sliderX() - 4) {
                dragging = setting;
                drag(x, y);
            }
        } else if (button == 0 || button == 1) {
            setting.stage(button == 1);
            canvas.click();
        }
    }

    /** Where the sidebar's way to the shader packs is, under the tabs. */
    private int shadersY() {
        return PAD + SEARCH + 6 + tabs.size() * TAB + 4;
    }

    public void drag(int x, int y) {
        if (dragging != null) {
            dragging.stageFraction((x - sliderX() - 1) / (float) (SLIDER - 3));
        } else if (draggingBar) {
            int thumb = thumbHeight();
            float fraction = (y - barGrab - listY) / (float) Math.max(1, listHeight - thumb);
            scrollTo(Math.round(fraction * (content - listHeight)));
        }
    }

    public void release() {
        dragging = null;
        draggingBar = false;
    }

    private Row rowAt(int x, int y) {
        if (x < listX || x >= listX + listWidth || y < listY || y >= listY + listHeight) {
            return null;
        }
        int at = y - listY + scroll;
        for (Row row : rows) {
            if (at >= row.y && at < row.y + ROW - 1) {
                return row;
            }
        }
        return null;
    }

    private int sliderX() {
        return listX + listWidth - 6 - SLIDER;
    }

    private int thumbHeight() {
        return Math.max(12, listHeight * listHeight / Math.max(1, content));
    }

    private int thumbY(int thumb) {
        return listY + (content > listHeight ? (listHeight - thumb) * scroll / (content - listHeight) : 0);
    }

    private int buttonX(int i) {
        return width - PAD - (3 - i) * (BUTTON_W + 4) + 4;
    }

    private boolean buttonEnabled(int i) {
        return i == 2 || pendingCount() > 0;
    }

    // Drawing

    public void draw(int mouseX, int mouseY) {
        drawSidebar(mouseX, mouseY);
        String title = search.isEmpty() ? tabs.get(tab).title : "Search";
        canvas.text(title, listX, PAD, WHITE);
        drawList(mouseX, mouseY);
        drawButtons(mouseX, mouseY);

        Row row = rowAt(mouseX, mouseY);
        Setting over = row != null ? row.setting : null;
        if (over != hovered) {
            hovered = over;
            hoverStart = System.currentTimeMillis();
        }
        if (over != null) {
            described = over;
        }
        if (panelWidth > 0) {
            if (described != null) {
                drawDescription(described, panelX, listY, panelWidth);
            }
        } else if (over != null && dragging == null && System.currentTimeMillis() - hoverStart >= TOOLTIP_DELAY) {
            int w = Math.min(200, width - 2 * PAD);
            List<Line> lines = description(over, w);
            int h = lines.size() * 10;
            int x = Math.min(mouseX + 12, width - w - PAD);
            int y = Math.clamp(mouseY + 12, PAD, Math.max(PAD, height - h - PAD));
            drawLines(lines, x, y, w);
        }
    }

    private void drawSidebar(int mouseX, int mouseY) {
        canvas.fill(0, 0, sideWidth, height, PANEL);
        // The search field: typing anywhere on the screen goes into it.
        int x0 = 6;
        int x1 = sideWidth - 6;
        int y0 = PAD;
        canvas.fill(x0, y0, x1, y0 + SEARCH, 0xFF000000);
        int border = search.isEmpty() ? 0xFF505050 : 0xFFA0A0A0;
        canvas.fill(x0, y0, x1, y0 + 1, border);
        canvas.fill(x0, y0 + SEARCH - 1, x1, y0 + SEARCH, border);
        canvas.fill(x0, y0, x0 + 1, y0 + SEARCH, border);
        canvas.fill(x1 - 1, y0, x1, y0 + SEARCH, border);
        if (search.isEmpty()) {
            canvas.text(canvas.trim("Type to search", x1 - x0 - 6), x0 + 3, y0 + 3, DIM);
        } else {
            String shown = search + ((System.currentTimeMillis() - opened) / 500 % 2 == 0 ? "_" : "");
            while (shown.length() > 1 && canvas.width(shown) > x1 - x0 - 6) {
                shown = shown.substring(1);
            }
            canvas.text(shown, x0 + 3, y0 + 3, WHITE);
        }
        int tabsY = PAD + SEARCH + 6;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            int y = tabsY + i * TAB;
            boolean selected = search.isEmpty() && i == tab;
            boolean over = mouseX < sideWidth && mouseY >= y && mouseY < y + TAB;
            if (selected) {
                canvas.fill(0, y, sideWidth, y + TAB, HOVER);
                canvas.fill(0, y, 2, y + TAB, ACCENT);
            } else if (over) {
                canvas.fill(0, y, sideWidth, y + TAB, 0x60000000);
            }
            boolean changed = false;
            for (Group group : t.groups) {
                for (Setting setting : group.settings) {
                    changed |= setting.pending();
                }
            }
            int color = changed ? CHANGED : selected || over ? WHITE : GREY;
            canvas.text(canvas.trim(t.title, sideWidth - 14), 8, y + 4, color);
        }
        int y = shadersY();
        boolean over = mouseX < sideWidth && mouseY >= y && mouseY < y + TAB;
        if (over) {
            canvas.fill(0, y, sideWidth, y + TAB, 0x60000000);
        }
        canvas.text(canvas.trim("Shader Packs...", sideWidth - 14), 8, y + 4, over ? WHITE : GREY);
    }

    private void drawList(int mouseX, int mouseY) {
        canvas.clip(listX, listY, listWidth, listHeight);
        Row over = rowAt(mouseX, mouseY);
        for (Row row : rows) {
            int y = listY + row.y - scroll;
            if (y + ROW <= listY || y >= listY + listHeight) {
                continue;
            }
            if (row.setting == null) {
                canvas.text(row.heading, listX + 2, y + 5, ACCENT);
                continue;
            }
            Setting setting = row.setting;
            boolean hot = row == over || setting == dragging;
            canvas.fill(listX, y, listX + listWidth, y + ROW - 1, hot ? HOVER : PANEL);
            String value = setting.pendingText();
            int valueWidth = canvas.width(value);
            int right = listX + listWidth - 6;
            int labelRoom;
            if (setting.slider()) {
                int sx = sliderX();
                int mid = y + (ROW - 1) / 2;
                canvas.fill(sx, mid - 1, sx + SLIDER, mid + 1, hot ? 0xFF909090 : 0xFF606060);
                int knob = sx + Math.round(setting.pendingFraction() * (SLIDER - 3));
                canvas.fill(knob, y + 4, knob + 3, y + ROW - 5, hot ? WHITE : 0xFFD0D0D0);
                canvas.text(value, sx - 6 - valueWidth, y + 5, WHITE);
                labelRoom = sx - 12 - valueWidth - (listX + 6);
            } else {
                canvas.text(value, right - valueWidth, y + 5, WHITE);
                labelRoom = right - valueWidth - 6 - (listX + 6);
            }
            canvas.text(canvas.trim(setting.label(), Math.max(10, labelRoom)), listX + 6, y + 5, setting.pending() ? CHANGED : WHITE);
        }
        if (rows.isEmpty()) {
            canvas.text("No setting matches \"" + search + "\"", listX + 2, listY + 5, GREY);
        }
        canvas.unclip();
        if (content > listHeight) {
            int barX = listX + listWidth + 3;
            int thumb = thumbHeight();
            int thumbY = thumbY(thumb);
            canvas.fill(barX, listY, barX + SCROLLBAR, listY + listHeight, 0x60000000);
            canvas.fill(barX, thumbY, barX + SCROLLBAR, thumbY + thumb, draggingBar ? WHITE : 0xFFA0A0A0);
        }
    }

    private void drawButtons(int mouseX, int mouseY) {
        int pending = pendingCount();
        if (pending > 0) {
            String text = pending == 1 ? "1 change to apply" : pending + " changes to apply";
            int x = buttonX(0) - 8 - canvas.width(text);
            if (x > listX) {
                canvas.text(text, x, height - PAD - BUTTON_H + 4, CHANGED);
            }
        }
        String[] labels = {"Undo", "Apply", "Done"};
        for (int i = 0; i < 3; i++) {
            int x = buttonX(i);
            int y = height - PAD - BUTTON_H;
            boolean enabled = buttonEnabled(i);
            boolean over = enabled && mouseX >= x && mouseX < x + BUTTON_W && mouseY >= y && mouseY < y + BUTTON_H;
            canvas.fill(x, y, x + BUTTON_W, y + BUTTON_H, over ? 0xE0303030 : HOVER);
            if (over) {
                canvas.fill(x, y + BUTTON_H - 1, x + BUTTON_W, y + BUTTON_H, ACCENT);
            }
            String label = labels[i];
            canvas.text(label, x + (BUTTON_W - canvas.width(label)) / 2, y + 4, enabled ? WHITE : DIM);
        }
    }

    /** The setting's name, what it does, its cost, what a change does and whether one is staged. */
    private List<Line> description(Setting setting, int width) {
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(setting.label(), WHITE));
        if (setting.tooltip() != null) {
            for (String line : canvas.wrap(setting.tooltip(), width)) {
                lines.add(new Line(line, 0xFFBBBBBB));
            }
        }
        if (setting.impact() != null || !setting.flags().isEmpty() || setting.pending()) {
            lines.add(new Line("", 0));
        }
        if (setting.impact() != null) {
            lines.add(new Line("Performance impact: " + setting.impact().text, setting.impact().color));
        }
        for (Setting.Flag flag : setting.flags()) {
            for (String line : canvas.wrap(flag.text, width)) {
                lines.add(new Line(line, 0xFFFFAA55));
            }
        }
        if (setting.pending()) {
            lines.add(new Line("Not applied yet", CHANGED));
        }
        return lines;
    }

    private void drawDescription(Setting setting, int x, int y, int width) {
        drawLines(description(setting, width), x, y, width);
    }

    private void drawLines(List<Line> lines, int x, int y, int width) {
        canvas.fill(x - 4, y - 4, x + width + 4, y + lines.size() * 10 + 2, HOVER);
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (!line.text.isEmpty()) {
                canvas.text(line.text, x, y + i * 10, line.color);
            }
        }
    }
}
