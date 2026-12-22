package dev.lich.ichor.options;

import java.util.ArrayList;
import java.util.List;

/**
 * One tab of the video settings: its rows in groups, each under a heading, in order. An entry is one of the
 * mod's {@link Option}s or a game option by the name of its {@code GameSettings.Options} constant ({@link Vanilla}; one
 * the running version doesn't have is left out).
 */
public final class Page {
    /** A game option, by its {@code GameSettings.Options} name. */
    public record Vanilla(String name) {
    }

    /** Rows under a heading: {@link Option}s and {@link Vanilla}s. */
    public record Group(String title, List<Object> entries) {
    }

    public final String title;
    public final List<Group> groups = new ArrayList<>();

    Page(String title) {
        this.title = title;
    }

    /** Adds a group of rows under the heading {@code title}: options, or game options' names. */
    Page group(String title, Object... entries) {
        List<Object> group = new ArrayList<>();
        for (Object entry : entries) {
            group.add(entry instanceof String name ? new Vanilla(name) : entry);
        }
        groups.add(new Group(title, group));
        return this;
    }
}
