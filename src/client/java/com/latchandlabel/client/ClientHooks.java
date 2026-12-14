package com.latchandlabel.client;

import com.latchandlabel.client.book.BookExportInteractionHandler;
import com.latchandlabel.client.book.BookScreenPrompt;
import com.latchandlabel.client.data.TagScopeResolver;
import com.latchandlabel.client.input.AltClickMoveToStorageHandler;
import com.latchandlabel.client.input.ClientInputHandler;
import com.latchandlabel.client.tagging.ContainerInteractionTracker;
import com.latchandlabel.client.tagging.ContainerScreenContextResolver;
import com.latchandlabel.client.tagging.ShulkerItemCategoryBridge;
import com.latchandlabel.client.ui.ContainerTagButtonManager;
import com.latchandlabel.client.dump.DumpCommand;
import com.latchandlabel.client.dump.DumpService;
import com.latchandlabel.client.find.ContainerObserver;
import com.latchandlabel.client.find.FindCommand;
import com.latchandlabel.client.find.FindHighlightRenderer;
import com.latchandlabel.client.find.FindResultState;
import com.latchandlabel.client.find.FindResultsHudRenderer;
import com.latchandlabel.client.inspect.FocusedTagBillboardRenderer;
import com.latchandlabel.client.sort.ChestGroupSortService;
import com.latchandlabel.client.inspect.InspectModeRenderer;
import com.latchandlabel.client.config.ConfigCommand;
import com.latchandlabel.client.tooltip.ItemCategoryTooltipHandler;
import com.latchandlabel.client.LatchLabel;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

public final class ClientHooks {
    /** Cached resolved scope to avoid calling setActiveScopeId on every tick when nothing changed. */
    private static TagScopeResolver.ResolvedScope lastResolvedScope = null;

    private ClientHooks() {
    }

    public static void register() {
        ClientInputHandler.register();
        AltClickMoveToStorageHandler.register();
        ContainerInteractionTracker.register();
        ShulkerItemCategoryBridge.register();
        BookExportInteractionHandler.register();
        BookScreenPrompt.register();
        ChestGroupSortService.register();
        FocusedTagBillboardRenderer.registerHud();
        FindResultsHudRenderer.registerHud();
        ChestGroupSortService.registerHud();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null) {
                LatchLabelClientState.storageTagReconciler().markScopeNotReady();
                lastResolvedScope = null;
                FindResultState.clear();
                return;
            }
            TagScopeResolver.ResolvedScope resolvedScope = TagScopeResolver.resolveCurrentScope(client);
            if (!resolvedScope.equals(lastResolvedScope)) {
                lastResolvedScope = resolvedScope;
                FindResultState.clear();
                LatchLabelClientState.dataManager().setActiveScopeId(
                        resolvedScope.primaryScopeId(),
                        resolvedScope.fallbackReadScopeIds()
                );
            }
            FindResultState.expireIfDue();
            LatchLabelClientState.storageTagReconciler().markScopeReady();
        });
        ClientTickEvents.END_CLIENT_TICK.register(BookExportInteractionHandler::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(ChestGroupSortService::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(DumpService::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(LatchLabelClientState.storageTagReconciler()::onClientTick);
        ClientChunkEvents.CHUNK_LOAD.register(LatchLabelClientState.storageTagReconciler()::onChunkLoad);
        ClientTickEvents.END_CLIENT_TICK.register(ShulkerItemCategoryBridge::onClientTick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            FindCommand.register(dispatcher);
            ConfigCommand.register(dispatcher);
            DumpCommand.register(dispatcher);
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            ContainerTagButtonManager.addIfSupported(client, screen, scaledWidth, scaledHeight);
            if (ContainerScreenContextResolver.isSupportedScreen(screen)) {
                ScreenEvents.remove(screen).register(removed -> ContainerObserver.onContainerClosed());
            }
        });

        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            ItemCategoryTooltipHandler.appendCategoryLine(stack, lines);
        });

        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            InspectModeRenderer.render(context);
            FindHighlightRenderer.render(context);
            ChestGroupSortService.renderSelection(context);
        });

        LatchLabel.LOGGER.info("Registered client API event hooks");
    }
}
