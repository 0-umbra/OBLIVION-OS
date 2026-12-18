package com.oblivion.os.renderer;

public class ViewTransformation {
    public int viewOffsetX;
    public int viewOffsetY;
    public int viewWidth;
    public int viewHeight;
    public float aspect;
    public float sceneScaleX;
    public float sceneScaleY;
    public float sceneOffsetX;
    public float sceneOffsetY;
    private int outerWidth, outerHeight, innerWidth, innerHeight;

    public float toSceneX(float x, boolean fullscreen) {
        return (x - (fullscreen ? 0 : viewOffsetX)) * innerWidth / Math.max(1, fullscreen ? outerWidth : viewWidth);
    }

    public float toSceneY(float y, boolean fullscreen) {
        // glViewport's offset is from the bottom, MotionEvent's from the top.
        int top = fullscreen ? 0 : outerHeight - viewHeight - viewOffsetY;
        return (y - top) * innerHeight / Math.max(1, fullscreen ? outerHeight : viewHeight);
    }

    public void update(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        this.outerWidth = outerWidth;
        this.outerHeight = outerHeight;
        this.innerWidth = innerWidth;
        this.innerHeight = innerHeight;
        aspect = Math.min((float)outerWidth / innerWidth, (float)outerHeight / innerHeight);
        viewWidth = (int)Math.ceil(innerWidth * aspect);
        viewHeight = (int)Math.ceil(innerHeight * aspect);
        viewOffsetX = (int)((outerWidth - innerWidth * aspect) * 0.5f);
        viewOffsetY = (int)((outerHeight - innerHeight * aspect) * 0.5f);

        sceneScaleX = (innerWidth * aspect) / outerWidth;
        sceneScaleY = (innerHeight * aspect) / outerHeight;
        sceneOffsetX = (innerWidth - innerWidth * sceneScaleX) * 0.5f;
        sceneOffsetY = (innerHeight - innerHeight * sceneScaleY) * 0.5f;
    }
}
