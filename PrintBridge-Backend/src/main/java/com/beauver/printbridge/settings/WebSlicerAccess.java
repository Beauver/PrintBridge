package com.beauver.printbridge.settings;

/** Who may use the web slicer (#108); it also needs server slicing switched on. */
public enum WebSlicerAccess {
    OFF,
    ADMINS,
    EVERYONE;

    /** Whether someone with this role may use it, regardless of server slicing. */
    public boolean allows(boolean admin) {
        return switch (this) {
            case OFF -> false;
            case ADMINS -> admin;
            case EVERYONE -> true;
        };
    }
}
