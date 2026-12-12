package com.winx.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Tools in sidebar order: grouped by {@link ToolSection}, registration order inside a group. */
public final class ToolRegistry {

    private final List<Tool> tools = new ArrayList<>();

    public ToolRegistry register(java.util.List<? extends Tool> list) {
        list.forEach(this::register);
        return this;
    }

    public ToolRegistry register(Tool tool) {
        if (find(tool.id()).isPresent()) {
            throw new IllegalArgumentException("Duplicate tool id: " + tool.id());
        }
        tools.add(tool);
        return this;
    }

    public List<Tool> all() {
        List<Tool> sorted = new ArrayList<>(tools);
        sorted.sort(java.util.Comparator.comparing(Tool::section)); // stable: keeps registration order
        return Collections.unmodifiableList(sorted);
    }

    public List<Tool> in(ToolSection section) {
        return all().stream().filter(t -> t.section() == section).toList();
    }

    public Optional<Tool> find(String id) {
        return tools.stream().filter(t -> t.id().equals(id)).findFirst();
    }
}
