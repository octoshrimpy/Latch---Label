package com.latchandlabel.client.render;

import com.latchandlabel.client.LatchLabel;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

public final class RenderLayerCompat {
    private RenderLayerCompat() {
    }

    // Own clone of vanilla DEBUG_FILLED_BOX. Iris drops geometry whose pipeline has no
    // assigned shader program, and it never assigns one to vanilla debug pipelines — so
    // highlights vanish when a shaderpack loads. With our own pipeline we can register it
    // with Iris (assignPipeline → BASIC, i.e. gbuffers_basic: untextured position+color).
    private static final RenderPipeline HIGHLIGHT_PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation("pipeline/latchlabel_highlight_filled_box")
                    .build()
    );

    private static final RenderType HIGHLIGHT_FILLED_BOX = RenderType.create(
            "latchlabel_highlight_filled_box",
            RenderSetup.builder(HIGHLIGHT_PIPELINE)
                    .sortOnUpload()
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .createRenderSetup()
    );

    static {
        registerWithIris();
    }

    // ponytail: reflection instead of an Iris compile dep — one call, stable v0 API.
    private static void registerWithIris() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return;
        }
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> programClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object basic = Enum.valueOf(programClass.asSubclass(Enum.class), "BASIC");
            apiClass.getMethod("assignPipeline", RenderPipeline.class, programClass)
                    .invoke(api, HIGHLIGHT_PIPELINE, basic);
        } catch (ReflectiveOperationException e) {
            LatchLabel.LOGGER.warn("Could not register highlight pipeline with Iris; highlights may be invisible with shaderpacks", e);
        }
    }

    public static RenderType debugFilledBox() {
        return HIGHLIGHT_FILLED_BOX;
    }
}
