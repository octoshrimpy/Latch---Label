package com.latchandlabel.client.input;

import com.latchandlabel.client.McCompat;
import com.latchandlabel.client.LatchLabel;
import com.latchandlabel.client.book.BookConfirmScreen;
import com.latchandlabel.client.book.BookExportImportService;
import com.latchandlabel.client.model.ChestKey;
import com.latchandlabel.client.store.TagStore;
import com.latchandlabel.client.config.InspectSettings;
import com.latchandlabel.client.config.KeybindSettings;
import com.latchandlabel.client.LatchLabelClientState;
import com.latchandlabel.client.find.FindCommand;
import com.latchandlabel.client.find.FindResultState;
import com.latchandlabel.client.find.FindSettings;
import com.latchandlabel.client.tagging.TaggingController;
import com.latchandlabel.client.targeting.ContainerTargeting;
import com.latchandlabel.client.ui.ContainerTagButtonManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public final class ClientInputHandler {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.parse("latchlabel:general")
    );

    private static KeyMapping openPickerKey;
    private static KeyMapping findShortcutKey;
    private static KeyMapping moveToStorageKey;
    private static KeyMapping findCycleKey;
    private static volatile boolean inspectModeActive;

    private ClientInputHandler() {
    }

    public static void register() {
        openPickerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.latchlabel.open_picker",
                McCompat.keyType(),
                KeybindSettings.openPickerKeyCode(),
                CATEGORY
        ));
        findShortcutKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.latchlabel.find_shortcut",
                McCompat.keyType(),
                KeybindSettings.findShortcutKeyCode(),
                CATEGORY
        ));
        moveToStorageKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.latchlabel.move_to_storage",
                McCompat.keyType(),
                KeybindSettings.moveToStorageKeyCode(),
                CATEGORY
        ));
        findCycleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.latchlabel.find_cycle",
                McCompat.keyType(),
                KeybindSettings.findCycleKeyCode(),
                CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(ClientInputHandler::onEndTick);
    }

    public static void reloadFromSettings() {
        if (openPickerKey == null) {
            return;
        }

        openPickerKey.setKey(McCompat.keyType().getOrCreate(KeybindSettings.openPickerKeyCode()));
        findShortcutKey.setKey(McCompat.keyType().getOrCreate(KeybindSettings.findShortcutKeyCode()));
        moveToStorageKey.setKey(McCompat.keyType().getOrCreate(KeybindSettings.moveToStorageKeyCode()));
        findCycleKey.setKey(McCompat.keyType().getOrCreate(KeybindSettings.findCycleKeyCode()));
        KeyMapping.resetMapping();
    }

    public static boolean isInspectModeActive() {
        return inspectModeActive;
    }

    public static boolean isAltDown() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return false;
        }
        return isModifierDown(client.getWindow(), InputConstants.KEY_LALT, InputConstants.KEY_RALT);
    }

    private static void onEndTick(Minecraft client) {
        if (client == null || client.getWindow() == null) {
            inspectModeActive = false;
            return;
        }

        Window window = client.getWindow();
        boolean isCtrlDown = isModifierDown(window, InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL);
        boolean isAltDown = isModifierDown(window, InputConstants.KEY_LALT, InputConstants.KEY_RALT);

        inspectModeActive = InspectSettings.isInspectActive(isAltDown);

        while (openPickerKey.consumeClick()) {
            onOpenPickerPressed(client, isAltDown, isCtrlDown);
        }
        while (findShortcutKey.consumeClick()) {
            onFindShortcutPressed(client);
        }
        while (moveToStorageKey.consumeClick()) {
            onMoveToStoragePressed(client);
        }
        while (findCycleKey.consumeClick()) {
            FindResultState.cycleTarget();
        }
    }

    private static void onOpenPickerPressed(Minecraft client, boolean isAltDown, boolean isCtrlDown) {
        Optional<ChestKey> target = ContainerTargeting.getTargetedContainer(client);
        if (target.isEmpty()) {
            if (client.player != null && tryBookInteraction(client)) {
                return;
            }
            return;
        }

        if (isCtrlDown) {
            LatchLabelClientState.tagStore().clearTag(target.get());
            LatchLabel.LOGGER.info("Cleared tag for {}", target.get().toStringKey());
            return;
        }

        if (isAltDown) {
            quickApplyLastUsed(target.get(), LatchLabelClientState.tagStore());
            return;
        }

        TaggingController.openPicker(client, target.get());
        LatchLabel.LOGGER.info("Opened picker for {}", target.get().toStringKey());
    }

    private static void quickApplyLastUsed(ChestKey chestKey, TagStore tagStore) {
        tagStore.getLastUsedCategoryId().ifPresent(lastUsed -> {
            tagStore.setTag(chestKey, lastUsed);
            LatchLabel.LOGGER.info("Applied last-used category '{}' to {}", lastUsed, chestKey.toStringKey());
        });
    }

    private static void onFindShortcutPressed(Minecraft client) {
        if (!FindSettings.allowFindKeybind()) {
            return;
        }
        FindCommand.runFromShortcut(client);
    }

    private static void onMoveToStoragePressed(Minecraft client) {
        ContainerTagButtonManager.triggerMoveToStorageForCurrentScreen(client);
    }

    private static boolean tryBookInteraction(Minecraft client) {
        ItemStack heldStack = client.player.getMainHandItem();
        if (heldStack.is(Items.WRITABLE_BOOK)) {
            McCompat.setScreen(client, new BookConfirmScreen(BookConfirmScreen.Mode.EXPORT_PICKER));
            return true;
        }
        if (heldStack.is(Items.WRITTEN_BOOK) && BookExportImportService.isLatchLabelBook(heldStack)) {
            McCompat.setScreen(client, new BookConfirmScreen(BookConfirmScreen.Mode.IMPORT));
            return true;
        }
        return false;
    }

    private static boolean isModifierDown(Window window, int leftKey, int rightKey) {
        return McCompat.isKeyDown(leftKey) || McCompat.isKeyDown(rightKey);
    }
}
