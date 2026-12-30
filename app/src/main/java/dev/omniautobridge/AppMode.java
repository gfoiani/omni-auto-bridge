package dev.omniautobridge;

/** What the user lets an app send to the car. */
enum AppMode {
    OFF,
    MESSAGES,
    /** Messages and every other alert. */
    EVERYTHING;

    boolean allows(NotificationKind kind) {
        return switch (kind) {
            case MESSAGE -> this != OFF;
            case ALERT -> this == EVERYTHING;
            case IGNORED -> false;
        };
    }
}
