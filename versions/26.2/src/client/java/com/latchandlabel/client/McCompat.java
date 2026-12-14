package com.latchandlabel.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import com.mojang.blaze3d.platform.InputConstants;

/** Shims MC/Gui API differences between Minecraft versions. This file: 26.2-snapshot-6. */
public final class McCompat {
    private McCompat() {}

    public static Screen getScreen(Minecraft mc) {
        return mc.gui.screen();
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        mc.gui.setScreen(screen);
    }

    public static Camera mainCamera(Minecraft mc) {
        return mc.gameRenderer.mainCamera();
    }

    public static Identifier dimensionId(Level level) {
        return level.dimension().identifier();
    }

    public static InputConstants.Type keyType() { return InputConstants.Type.KEYSYM; }
    public static boolean isKeyDown(int key) { return InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), key); }

    public static RenderPipeline highlightPipeline() {
        return RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation("pipeline/latchlabel_highlight_filled_box")
                .build());
    }
}
