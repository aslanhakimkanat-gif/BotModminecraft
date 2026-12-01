package com.example.helperbot;

/** Режимы бота: команда, название и сообщение. */
public enum BotMode {
    FOLLOW("follow", "Следует и защищает"),
    GUARD("guard", "Охраняет место"),
    WOOD("wood", "Рубит деревья"),
    MINE("mine", "Копает руду"),
    FARM("farm", "Фермер"),
    FISH("fish", "Рыбачит"),
    STAY("stay", "Ждёт");

    public final String command;
    public final String title;

    BotMode(String command, String title) {
        this.command = command;
        this.title = title;
    }

    public BotMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public boolean isWork() {
        return this == WOOD || this == MINE || this == FARM || this == FISH;
    }

    public static BotMode byName(String name) {
        for (BotMode mode : values()) {
            if (mode.name().equals(name)) {
                return mode;
            }
        }
        return FOLLOW;
    }
}
