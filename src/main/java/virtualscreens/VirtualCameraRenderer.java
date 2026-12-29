package virtualscreens;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.GL20;
import arc.graphics.Gl;
import arc.graphics.Texture;
import arc.graphics.g2d.Batch;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.SpriteBatch;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mat;
import arc.math.Mathf;
import arc.util.Disposable;
import arc.util.Log;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.core.Renderer;
import mindustry.game.MapObjectives;
import mindustry.gen.Drawc;
import mindustry.gen.Groups;
import mindustry.graphics.CacheLayer;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Renders an independent Mindustry world view into an off-screen FrameBuffer
 * while saving and restoring camera, renderer scale, and projection state.
 */
public class VirtualCameraRenderer implements Disposable {
    public static final int MIN_WIDTH = 160;
    public static final int MIN_HEIGHT = 120;
    public static final int MAX_WIDTH = 1920;
    public static final int MAX_HEIGHT = 1080;
    /** Longest side of a view on Android. */
    public static final int TOUCH_MAX_SIZE = 1280;

    private FrameBuffer fbo;
    /** Stands in for the game's screen-sized effect buffer, which would be wasteful for a small view. */
    private FrameBuffer effects;
    private final TextureRegion region = new TextureRegion();
    private final Mat prevProj = new Mat();
    private final Mat prevTrans = new Mat();
    private final Color prevColor = new Color();

    /** Reused by {@link #readPixels()}. */
    private ByteBuffer pixels;
    private int fboWidth = 0;
    private int fboHeight = 0;
    private boolean hasFrame = false;

    public TextureRegion getRegion() {
        return region;
    }

    public boolean hasFrame() {
        return hasFrame && fbo != null;
    }

    public int getWidth() {
        return fboWidth;
    }

    public int getHeight() {
        return fboHeight;
    }

    /**
     * Safely allocates or resizes the backing FrameBuffer, clamped to safe GPU bounds.
     */
    public void ensureSize(int targetW, int targetH) {
        int w = Mathf.clamp(targetW, MIN_WIDTH, MAX_WIDTH);
        int h = Mathf.clamp(targetH, MIN_HEIGHT, MAX_HEIGHT);
        if (fbo != null && w == fboWidth && h == fboHeight) {
            return;
        }
        disposeFbo();
        fbo = new FrameBuffer(w, h);
        effects = new FrameBuffer(w, h);
        Texture tex = fbo.getTexture();
        tex.setFilter(Texture.TextureFilter.linear);
        region.set(tex);
        region.flip(false, true);
        fboWidth = w;
        fboHeight = h;
        hasFrame = false;
    }

    /** Reads the last frame back from the GPU as RGBA pixels, bottom row first. */
    public IntBuffer readPixels() {
        int bytes = fboWidth * fboHeight * 4;
        if (pixels == null || pixels.capacity() != bytes) {
            pixels = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
        }
        pixels.clear();
        fbo.begin();
        try {
            Gl.pixelStorei(Gl.packAlignment, 1);
            Gl.readPixels(0, 0, fboWidth, fboHeight, Gl.rgba, Gl.unsignedByte, pixels);
        } finally {
            fbo.end();
        }
        return pixels.asIntBuffer();
    }

    /**
     * Renders the world centered at (camX, camY) with the given zoom scale into the FBO.
     * Always restores global camera, renderer scale, and Draw matrices.
     */
    public void render(float camX, float camY, float zoomScale, int targetW, int targetH) {
        if (VirtualScreenManager.isRenderingVirtual || Vars.state == null || !Vars.state.isGame()) {
            return;
        }
        if (Vars.renderer == null || Core.camera == null) {
            return;
        }

        ensureSize(targetW, targetH);
        if (fbo == null) {
            return;
        }

        float scale = Mathf.clamp(zoomScale, 0.05f, 8f);
        float prevCamX = Core.camera.position.x;
        float prevCamY = Core.camera.position.y;
        float prevCamW = Core.camera.width;
        float prevCamH = Core.camera.height;
        float prevScale = Vars.renderer.getScale();
        prevProj.set(Draw.proj());
        prevTrans.set(Draw.trans());
        prevColor.set(Draw.getColor());

        FrameBuffer prevEffects = Vars.renderer.effectBuffer;
        Batch prevBatch = Core.batch;

        Draw.flush();
        VirtualScreenManager.isRenderingVirtual = true;
        try {
            BlockViewSwap.begin();
            Vars.renderer.effectBuffer = effects;
            fbo.begin(Color.clear);
            Core.gl.glClearColor(0f, 0f, 0f, 1f);
            Core.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

            // Set virtual camera bounds in world units.
            Core.camera.position.set(camX, camY);
            Core.camera.width = fboWidth / scale;
            Core.camera.height = fboHeight / scale;
            Core.camera.update();

            Vars.renderer.setScale(scale);
            Draw.proj(Core.camera.mat);
            Draw.trans().idt();
            Draw.reset();

            renderWorldLayers();

            Draw.flush();
            hasFrame = true;
        } catch (Throwable t) {
            VirtualScreenManager.reportRenderError(t);
            // The image may be half drawn.
            hasFrame = false;
            // First, because everything below draws what is still queued, which could fail again.
            resetDrawing(prevBatch);
        } finally {
            try {
                try {
                    // Still open if the error came while shields or build beams were drawn.
                    if (effects.isBound()) effects.end();
                    fbo.end();
                } catch (Throwable ignored) {
                }

                // Restore block lists, camera, renderer scale, and Draw state unconditionally.
                BlockViewSwap.end();
                Vars.renderer.effectBuffer = prevEffects;
                Core.camera.position.set(prevCamX, prevCamY);
                Core.camera.width = prevCamW;
                Core.camera.height = prevCamH;
                Core.camera.update();

                Vars.renderer.setScale(prevScale);
                Draw.proj(prevProj);
                Draw.trans(prevTrans);
                Draw.color(prevColor);
                Draw.flush();
            } finally {
                VirtualScreenManager.isRenderingVirtual = false;
            }
        }
    }

    /**
     * Makes the game's sprite batch usable again after an error. The batch marks itself as busy while it
     * draws its queue, and an error leaves it that way: the game would then draw everything unsorted until it
     * is restarted. The fields are not public.
     */
    static void resetDrawing(Batch batch) {
        // Some drawing code switches to another batch for a moment.
        Core.batch = batch;
        try {
            if (batch instanceof SpriteBatch) {
                Reflect.set(SpriteBatch.class, batch, "flushing", false);
                Reflect.set(SpriteBatch.class, batch, "numRequests", 0);
                Reflect.set(SpriteBatch.class, batch, "requestVertOffset", 0);
            }
            Draw.discard();
            Draw.sort(false);
            Draw.shader();
            Draw.blend();
            Draw.zTransform();
            Draw.reset();
        } catch (Throwable t) {
            Log.err("[VirtualScreener] Could not reset drawing after an error. Restart the game if it looks wrong.", t);
        }
    }

    /**
     * Mirrors the world part of {@code Renderer.draw()} for the virtual camera, in the same order,
     * without firing Trigger events or touching HUD, overlays, bloom or pixelator.
     * Check this against the game's renderer when updating the Mindustry version.
     */
    private void renderWorldLayers() {
        Renderer renderer = Vars.renderer;

        renderer.blocks.checkChanges();
        renderer.blocks.processBlocks();

        Draw.sort(true);
        try {
            // drawBackground() is protected in Renderer.
            Draw.draw(Layer.background, () -> Reflect.invoke(Renderer.class, renderer, "drawBackground", new Object[0]));
            Draw.draw(Layer.floor, () -> renderer.blocks.floor.drawFloor());
            Draw.draw(Layer.block - 1, () -> renderer.blocks.drawShadows());
            // Static walls live in their own floor cache layer.
            Draw.draw(Layer.block - 0.09f, () -> {
                renderer.blocks.floor.beginDraw();
                renderer.blocks.floor.drawLayer(CacheLayer.walls);
            });

            Draw.drawRange(Layer.blockBuilding, () -> Draw.shader(Shaders.blockbuild, true), Draw::shader);

            for (Renderer.EnvRenderer env : renderer.envRenderers) {
                if ((env.env & Vars.state.rules.env) == env.env) {
                    env.renderer.run();
                }
            }

            drawMarkers(renderer);

            if (Vars.state.rules.lighting && renderer.drawLight) {
                Draw.draw(Layer.light, renderer.lights::draw);
            }
            if (Vars.enableDarkness) {
                Draw.draw(Layer.darkness, () -> renderer.blocks.drawDarkness());
            }

            if (renderer.animateShields && Shaders.shield != null) {
                Draw.drawRange(Layer.shields, 1f,
                        () -> renderer.effectBuffer.begin(Color.clear),
                        () -> {
                            renderer.effectBuffer.end();
                            renderer.effectBuffer.blit(Shaders.shield);
                        });
                Draw.drawRange(Layer.buildBeam, 1f,
                        () -> renderer.effectBuffer.begin(Color.clear),
                        () -> {
                            renderer.effectBuffer.end();
                            renderer.effectBuffer.blit(Shaders.buildBeam);
                        });
            }

            if (Vars.state.rules.fog) {
                Draw.draw(Layer.fogOfWar, () -> renderer.fog.drawFog());
            }

            // Must be called directly: it sets its own layers and relies on sorting.
            renderer.blocks.drawBlocks();
            Groups.draw.draw(Drawc::draw);

            Draw.reset();
            Draw.flush();
        } finally {
            Draw.sort(false);
        }
    }

    /** World-processor and objective markers. */
    private void drawMarkers(Renderer renderer) {
        float scale = 4f / renderer.getDisplayScale();

        Vars.state.rules.objectives.eachRunning(objective -> {
            for (MapObjectives.ObjectiveMarker marker : objective.markers) {
                if (marker.world != -1) {
                    marker.draw(marker.autoscale ? scale : 1f);
                }
            }
        });
        for (MapObjectives.ObjectiveMarker marker : Vars.state.markers.worldMarkers) {
            marker.draw(marker.autoscale ? scale : 1f);
        }
        Draw.reset();

        renderer.lights.add(() -> {
            Vars.state.rules.objectives.eachRunning(objective -> {
                for (MapObjectives.ObjectiveMarker marker : objective.markers) {
                    if (marker.world != -1) {
                        marker.drawLight(marker.autoscale ? scale : 1f);
                    }
                }
            });
            for (MapObjectives.ObjectiveMarker marker : Vars.state.markers.lightMarkers) {
                marker.drawLight(marker.autoscale ? scale : 1f);
            }
            Draw.reset();
        });
    }

    private void disposeFbo() {
        if (fbo != null) {
            try {
                fbo.dispose();
            } catch (Throwable ignored) {
            }
            fbo = null;
        }
        if (effects != null) {
            try {
                effects.dispose();
            } catch (Throwable ignored) {
            }
            effects = null;
        }
        hasFrame = false;
    }

    @Override
    public void dispose() {
        disposeFbo();
        fboWidth = 0;
        fboHeight = 0;
    }
}
