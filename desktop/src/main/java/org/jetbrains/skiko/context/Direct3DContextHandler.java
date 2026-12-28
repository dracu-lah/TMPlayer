/*
 * Copyright 2019-2026 JetBrains s.r.o. and Skiko contributors.
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations.
 *
 * Modified for TMPlayer, 2026-12-28: translated from Skiko v0.150.2's Direct3DContextHandler.kt to
 * Java; asks whether the graphics device was lost before using the swap chain
 * (com.tmplayer.desktop.os.DeviceLoss); forgets the surfaces it closes.
 */
package org.jetbrains.skiko.context;

import com.tmplayer.desktop.os.DeviceLoss;
import com.tmplayer.desktop.os.SwapChain;
import java.lang.ref.Reference;
import org.jetbrains.skia.DirectContext;
import org.jetbrains.skia.Surface;
import org.jetbrains.skia.SurfaceProps;
import org.jetbrains.skia.impl.NativeKt;
import org.jetbrains.skiko.LayerDrawScope;
import org.jetbrains.skiko.RenderException;
import org.jetbrains.skiko.SkiaLayer;
import org.jetbrains.skiko.redrawer.Direct3DRedrawer;

/**
 * Takes the place of the class of the same name in the skiko-awt jar, which the build removes from
 * packages (StoreRuntimeJars). Gone with the first Skiko that survives a lost device itself.
 */
public final class Direct3DContextHandler extends ContextBasedContextHandler {
    private final int bufferCount = 2;
    private Surface[] surfaces = new Surface[bufferCount];
    private int currentWidth;
    private int currentHeight;
    private DeviceLoss loss;

    public Direct3DContextHandler(SkiaLayer layer) {
        super(layer, "Direct3D");
    }

    private final boolean isSurfacesNull() {
        for (Surface surface : surfaces) {
            if (surface != null) {
                return false;
            }
        }
        return true;
    }

    private final Direct3DRedrawer getDirectXRedrawer() {
        return (Direct3DRedrawer) getLayer().getRedrawer$skiko();
    }

    @Override
    protected DirectContext makeContext() {
        return getDirectXRedrawer().makeContext();
    }

    private final boolean isSizeChanged(int width, int height) {
        if (width != currentWidth || height != currentHeight) {
            currentWidth = width;
            currentHeight = height;
            return true;
        }
        return false;
    }

    @Override
    protected void initCanvas(LayerDrawScope scope) {
        DirectContext context = getContext();
        if (context == null) {
            return;
        }
        Direct3DRedrawer redrawer = getDirectXRedrawer();
        if (loss == null) {
            loss = DeviceLoss.of(getLayer(), redrawer);
        }
        // Direct3D can't work with zero size.
        // Don't rewrite code to skipping, as we need the whole pipeline in zero case too
        // (drawing -> flushing -> swapping -> waiting for vsync)
        int width = Math.max(scope.getScaledLayerWidth(), 1);
        int height = Math.max(scope.getScaledLayerHeight(), 1);
        loss.draw(new SwapChain() {
            @Override
            public boolean needsSurfaces(int width, int height) {
                return isSizeChanged(width, height) || isSurfacesNull();
            }

            @Override
            public void closeSurfaces() {
                disposeCanvas();
            }

            @Override
            public void flushContext() {
                context.flush();
            }

            @Override
            public boolean resize(int width, int height) {
                return redrawer.changeSize(width, height);
            }

            @Override
            public void makeSurface(int index, int width, int height) {
                try {
                    SurfaceProps surfaceProps = new SurfaceProps(scope.getPixelGeometry());
                    surfaces[index] = redrawer.makeSurface(NativeKt.getPtr(context), width, height, surfaceProps, index);
                } finally {
                    Reference.reachabilityFence(context);
                }
            }

            @Override
            public void initFence() {
                redrawer.initFence();
            }

            @Override
            public void useBackBuffer() {
                setSurface(surfaces[redrawer.getBufferIndex()]);
                setCanvas(getSurface().getCanvas());
            }

            @Override
            public RuntimeException lost(String message) {
                return new RenderException(message, null);
            }
        }, width, height, bufferCount);
    }

    @Override
    protected void flush(LayerDrawScope scope) {
        DirectContext context = getContext();
        if (context == null) {
            return;
        }
        Surface surface = getSurface();
        if (surface == null) {
            return;
        }
        try {
            flush(NativeKt.getPtr(context), NativeKt.getPtr(surface));
        } finally {
            Reference.reachabilityFence(context);
            Reference.reachabilityFence(surface);
        }
    }

    @Override
    protected void disposeCanvas() {
        // Skiko disposes a lost renderer's handler again, and a second close throws.
        setSurface(null);
        setCanvas(null);
        for (int bufferIndex = 0; bufferIndex < bufferCount; bufferIndex++) {
            Surface surface = surfaces[bufferIndex];
            surfaces[bufferIndex] = null;
            if (surface != null) {
                surface.close();
            }
        }
    }

    @Override
    public String rendererInfo() {
        return super.rendererInfo()
                + "Video card: " + getDirectXRedrawer().getAdapterName() + "\n"
                + "Total VRAM: " + getDirectXRedrawer().getAdapterMemorySize() / 1024 / 1024 + " MB\n";
    }

    private final native void flush(long context, long surface);
}
