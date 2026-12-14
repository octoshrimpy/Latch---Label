package com.latchandlabel.client.config;

import com.mojang.blaze3d.platform.InputConstants;

/** Holds the configurable key codes (GLFW pre-26.3, SDL scancodes 26.3+) for the mod's keybindings. */
public final class KeybindSettings {
    private static int openPickerKeyCode = InputConstants.KEY_B;
    private static int findShortcutKeyCode = InputConstants.UNKNOWN.getValue();
    private static int moveToStorageKeyCode = InputConstants.UNKNOWN.getValue();
    private static int findCycleKeyCode = InputConstants.UNKNOWN.getValue();

    private KeybindSettings() {
    }

    public static int openPickerKeyCode() {
        return openPickerKeyCode;
    }

    public static void setOpenPickerKeyCode(int keyCode) {
        openPickerKeyCode = keyCode;
    }

    public static int findShortcutKeyCode() {
        return findShortcutKeyCode;
    }

    public static void setFindShortcutKeyCode(int keyCode) {
        findShortcutKeyCode = keyCode;
    }

    public static int moveToStorageKeyCode() {
        return moveToStorageKeyCode;
    }

    public static void setMoveToStorageKeyCode(int keyCode) {
        moveToStorageKeyCode = keyCode;
    }

    public static int findCycleKeyCode() {
        return findCycleKeyCode;
    }

    public static void setFindCycleKeyCode(int keyCode) {
        findCycleKeyCode = keyCode;
    }
}
