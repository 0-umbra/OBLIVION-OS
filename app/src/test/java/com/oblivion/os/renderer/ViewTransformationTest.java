package com.oblivion.os.renderer;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class ViewTransformationTest {
    @Test public void sameRenderAndHitCoordinatesInFitAndFullscreen() {
        ViewTransformation transform = new ViewTransformation();
        transform.update(1600, 720, 1280, 720);
        assertEquals(0f, transform.toSceneX(160f, false), 0.001f);
        assertEquals(1200f, transform.toSceneX(1360f, false), 0.001f);
        assertEquals(1088f, transform.toSceneX(1360f, true), 0.001f);
        assertEquals(700f, transform.toSceneY(700f, false), 0.001f);
    }

    @Test public void fitCoordinatesRespectTopLetterboxEvenWithUnevenRounding() {
        ViewTransformation transform = new ViewTransformation();
        transform.update(1200, 721, 1200, 640);
        assertEquals(0f, transform.toSceneY(41f, false), 0.001f);
        assertEquals(639f, transform.toSceneY(680f, false), 0.001f);
        assertEquals(640f, transform.toSceneY(721f, true), 0.001f);
    }
}
