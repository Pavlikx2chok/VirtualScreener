package virtualscreens;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.GL20;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.math.Mat;
import arc.math.Mathf;
import arc.util.Disposable;
import arc.util.Log;
import mindustry.Vars;
import mindustry.core.Renderer;
import mindustry.gen.Groups;
import mindustry.graphics.Layer;

/**
 * Renders an independent Mindustry world view into an off-screen FrameBuffer
 * while saving and restoring camera, renderer scale, and projection state.
 */
public class VirtualCameraRenderer implements Disposable {
    public static final int MIN_WIDTH = 160;
    public static final int MIN_HEIGHT = 120;
    public static final int MAX_WIDTH = 1280;
    public static final int MAX_HEIGHT = 720;

    private FrameBuffer fbo;
    private final TextureRegion region = new TextureRegion();
    private final Mat prevProj = new Mat();
    private final Mat prevTrans = new Mat();
    private final Color prevColor = new Color();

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
        Texture tex = fbo.getTexture();
        tex.setFilter(Texture.TextureFilter.linear);
        region.set(tex);
        region.flip(false, true);
        fboWidth = w;
        fboHeight = h;
        hasFrame = false;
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

        float scale = Mathf.clamp(zoomScale, 0.25f, 8f);
        float prevCamX = Core.camera.position.x;
        float prevCamY = Core.camera.position.y;
        float prevCamW = Core.camera.width;
        float prevCamH = Core.camera.height;
        float prevScale = Vars.renderer.getScale();
        boolean prevDrawHud = Vars.ui != null && Vars.ui.hudfrag != null;
        prevProj.set(Draw.proj());
        prevTrans.set(Draw.trans());
        prevColor.set(Draw.getColor());

        Draw.flush();
        VirtualScreenManager.isRenderingVirtual = true;
        try {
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
        } finally {
            try {
                if (fbo != null) {
                    fbo.end();
                }
            } catch (Throwable ignored) {
            }

            // Restore camera, renderer scale, and Draw state unconditionally.
            Core.camera.position.set(prevCamX, prevCamY);
            Core.camera.width = prevCamW;
            Core.camera.height = prevCamH;
            Core.camera.update();

            Vars.renderer.setScale(prevScale);
            Draw.proj(prevProj);
            Draw.trans(prevTrans);
            Draw.color(prevColor);
            Draw.flush();

            VirtualScreenManager.isRenderingVirtual = false;
        }
        // Keep variable referenced only to avoid unused warning if removed later.
        if (!prevDrawHud && false) {
            Log.debug("HUD unavailable");
        }
    }

    /**
     * Draws world layers (floor, blocks, units, bullets, effects, darkness, fog) within the
     * virtual camera bounds without firing Trigger events or touching HUD/pixelator.
     */
    private void renderWorldLayers() {
        Renderer renderer = Vars.renderer;
        float halfW = Core.camera.width * 0.5f;
        float halfH = Core.camera.height * 0.5f;
        float minX = Core.camera.position.x - halfW;
        float maxX = Core.camera.position.x + halfW;
        float minY = Core.camera.position.y - halfH;
        float maxY = Core.camera.position.y + halfH;

        Draw.sort(true);
        try {
            renderer.blocks.checkChanges();
            renderer.blocks.processBlocks();

            Draw.draw(Layer.floor, () -> renderer.blocks.floor.drawFloor());
            Draw.draw(Layer.block, () -> renderer.blocks.drawBlocks());
            Groups.draw.draw(d -> {
                float pad = d.clipSize();
                float dx = d.x();
                float dy = d.y();
                if (dx + pad >= minX && dx - pad <= maxX && dy + pad >= minY && dy - pad <= maxY) {
                    d.draw();
                }
            });
            // Cover what the player cannot see, under the same conditions as the main renderer.
            if (Vars.enableDarkness) {
                Draw.draw(Layer.darkness, () -> renderer.blocks.drawDarkness());
            }
            if (Vars.state.rules.fog) {
                Draw.draw(Layer.fogOfWar, () -> renderer.fog.drawFog());
            }
            Draw.flush();
        } finally {
            Draw.sort(false);
        }
    }

    private void disposeFbo() {
        if (fbo != null) {
            try {
                fbo.dispose();
            } catch (Throwable ignored) {
            }
            fbo = null;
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
