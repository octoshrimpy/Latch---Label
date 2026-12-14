package com.latchandlabel.client.render;

import com.latchandlabel.client.LatchLabel;
import com.latchandlabel.client.McCompat;
import net.fabricmc.loader.api.FabricLoader;
import java.lang.reflect.Method;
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
    // RenderPipeline moved packages in 26.3; McCompat builds it, `var` keeps this file version-agnostic.
    private static final RenderType HIGHLIGHT_FILLED_BOX;

    static {
        var pipeline = McCompat.highlightPipeline();
        HIGHLIGHT_FILLED_BOX = RenderType.create(
                "latchlabel_highlight_filled_box",
                RenderSetup.builder(pipeline)
                        .sortOnUpload()
                        .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                        .createRenderSetup()
        );
        registerWithIris(pipeline);
    }

    // ponytail: reflection instead of an Iris compile dep — one call, stable v0 API.
    private static void registerWithIris(Object pipeline) {
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return;
        }
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> programClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object basic = Enum.valueOf(programClass.asSubclass(Enum.class), "BASIC");
            for (Method m : apiClass.getMethods()) {
                if (m.getName().equals("assignPipeline") && m.getParameterCount() == 2) {
                    m.invoke(api, pipeline, basic);
                    return;
                }
            }
            LatchLabel.LOGGER.warn("Iris has no assignPipeline; highlights may be invisible with shaderpacks");
        } catch (ReflectiveOperationException e) {
            LatchLabel.LOGGER.warn("Could not register highlight pipeline with Iris; highlights may be invisible with shaderpacks", e);
        }
    }

    public static RenderType debugFilledBox() {
        return HIGHLIGHT_FILLED_BOX;
    }
}
