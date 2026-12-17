package com.oblivion.os.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.oblivion.os.win32.MSBitmap;
import com.oblivion.os.container.Container;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.xenvironment.RootFS;
import com.oblivion.os.xserver.ScreenInfo;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

public abstract class WineThemeManager {
    public enum Theme {LIGHT, DARK}
    public enum BackgroundType {IMAGE, COLOR}
    public static final String DEFAULT_DESKTOP_THEME = Theme.LIGHT+","+BackgroundType.IMAGE+",#29231E,0";
    public static final String DEFAULT_WALLPAPER_ID = "wallpaper-1";
    private static final String DEFAULT_WALLPAPER_ASSET_VERSION = "oblivion-horizon-v1";

    public static class ThemeInfo {
        public final Theme theme;
        public final BackgroundType backgroundType;
        public final int backgroundColor;
        public final String wallpaperId;

        public ThemeInfo(String value) {
            String[] values = value.split(",");
            theme = Theme.valueOf(values[0]);

            if (values.length < 3) {
                backgroundColor = Color.parseColor(values[1]);
                backgroundType = BackgroundType.IMAGE;
            }
            else {
                backgroundType = BackgroundType.valueOf(values[1]);
                backgroundColor = Color.parseColor(values[2]);
            }

            String lastValue = values[values.length-1];
            wallpaperId = lastValue.startsWith("wallpaper-") ? lastValue
                : (lastValue.equals("0") || values.length < 4 ? DEFAULT_WALLPAPER_ID : "user-wallpaper");
        }
    }

    /**
     * Includes the packaged wallpaper revision only for the built-in default. This causes an
     * existing container to refresh after an app update without touching custom wallpapers or
     * container configuration.
     */
    public static String getCacheKey(Container container, ScreenInfo screenInfo) {
        String desktopTheme = container.getDesktopTheme();
        ThemeInfo themeInfo = new ThemeInfo(desktopTheme);
        String revision = "guest-wallpaper-v2";
        if (themeInfo.backgroundType == BackgroundType.IMAGE) {
            if (themeInfo.wallpaperId.equals("user-wallpaper")) {
                File file = getUserWallpaperFile(container);
                revision += ":" + file.lastModified() + ":" + file.length();
            }
            else if (themeInfo.wallpaperId.equals(DEFAULT_WALLPAPER_ID)) revision += ":" + DEFAULT_WALLPAPER_ASSET_VERSION;
        }
        return desktopTheme + "," + screenInfo + "," + revision;
    }

    public static boolean apply(Context context, Container container, ThemeInfo themeInfo, ScreenInfo screenInfo) {
        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        String background = Color.red(themeInfo.backgroundColor)+" "+Color.green(themeInfo.backgroundColor)+" "+Color.blue(themeInfo.backgroundColor);
        boolean bitmapWritten = false;
        if (themeInfo.backgroundType == BackgroundType.IMAGE) {
            try {
                bitmapWritten = createWallpaperBMPFile(context, container, themeInfo.wallpaperId, screenInfo);
            }
            catch (OutOfMemoryError pressure) {
                DiagnosticLog.event(context, "GUEST WALLPAPER", "Memory pressure; using a solid guest desktop for container " + container.id);
            }
        }

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (bitmapWritten) {
                registryEditor.setStringValue("Control Panel\\Desktop", "Wallpaper", RootFS.getDosUserCachePath()+"\\wallpaper.bmp");
            }
            else registryEditor.removeValue("Control Panel\\Desktop", "Wallpaper");

            if (themeInfo.theme == Theme.LIGHT) {
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveBorder", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveTitle", "96 125 139");
                registryEditor.setStringValue("Control Panel\\Colors", "Background", background);
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonAlternateFace", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonDkShadow", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonFace", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonHilight", "224 224 224");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonLight", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonShadow", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientActiveTitle", "96 125 139");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientInactiveTitle", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "GrayText", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "Hilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "HilightText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "HotTrackingColor", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveBorder", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitle", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitleText", "200 200 200");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoWindow", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Menu", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuBar", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuHilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "Scrollbar", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "TitleText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Window", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowFrame", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowText", "0 0 0");
            }
            else if (themeInfo.theme == Theme.DARK) {
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveBorder", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "Background", background);
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonAlternateFace", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonDkShadow", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonFace", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonHilight", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonLight", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonShadow", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientActiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientInactiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "GrayText", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "Hilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "HilightText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "HotTrackingColor", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveBorder", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitleText", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoWindow", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Menu", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuBar", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuHilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Scrollbar", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "TitleText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Window", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowFrame", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowText", "255 255 255");
            }
        }
        return themeInfo.backgroundType != BackgroundType.IMAGE || bitmapWritten;
    }

    private static boolean createWallpaperBMPFile(Context context, Container container, String wallpaperId, ScreenInfo screenInfo) {
        float factor = Math.min(1920f / screenInfo.width, Math.min(1080f, Math.max(480f, screenInfo.height)) / screenInfo.height);
        int outputWidth = Math.max(1, (int)(screenInfo.width * factor));
        int outputHeight = Math.max(1, (int)(screenInfo.height * factor));
        Bitmap custom = null;
        if (wallpaperId.equals("user-wallpaper")) {
            custom = decodeUserWallpaper(getUserWallpaperFile(container), 1280);
            if (custom == null) {
                DiagnosticLog.event(context, "GUEST WALLPAPER", "Custom image unavailable for container " + container.id + "; using packaged artwork");
                wallpaperId = DEFAULT_WALLPAPER_ID;
            }
        }
        Bitmap outputBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Canvas canvas = new Canvas(outputBitmap);
        try {
            if (custom != null) {
                canvas.drawBitmap(custom, null, new Rect(0, 0, outputWidth, outputHeight), paint);
            }
            else if (wallpaperId.startsWith("wallpaper-")) {
                String wallpaperDir = "wallpapers/"+wallpaperId;
                JSONObject config;
                try {
                    config = new JSONObject(FileUtils.readString(context, wallpaperDir+"/config.json"));
                }
                catch (JSONException e) {
                    return false;
                }

                int primaryColor = Color.parseColor(config.optString("primaryColor", "#ffffff"));
                int secondaryColor = Color.parseColor(config.optString("secondaryColor", "#ffffff"));
                String orientation = config.optString("orientation", "none");
                String mode = config.optString("mode", "legacy");
                float scale = (float)config.optDouble("scale", 1.0);
                Bitmap wallpaperBitmap = ImageUtils.getBitmapFromAsset(context, wallpaperDir+"/image.png",
                    Math.min(Math.max(outputWidth, outputHeight), 1920));
                if (wallpaperBitmap == null) return false;
                paint.setStyle(Paint.Style.FILL);

                if (orientation.equals("horizontal")) {
                    paint.setColor(primaryColor);
                    canvas.drawRect(0, 0, outputWidth * 0.5f, outputHeight, paint);
                    paint.setColor(secondaryColor);
                    canvas.drawRect(outputWidth * 0.5f, 0, outputWidth, outputHeight, paint);
                }
                else if (orientation.equals("vertical")) {
                    paint.setColor(primaryColor);
                    canvas.drawRect(0, 0, outputWidth, outputHeight * 0.5f, paint);
                    paint.setColor(secondaryColor);
                    canvas.drawRect(0, outputHeight * 0.5f, outputWidth, outputHeight, paint);
                }

                if (mode.equals("cover")) {
                    float sourceRatio = (float)wallpaperBitmap.getWidth() / wallpaperBitmap.getHeight();
                    float targetRatio = (float)outputWidth / outputHeight;
                    Rect srcRect;
                    if (sourceRatio > targetRatio) {
                        int cropWidth = Math.round(wallpaperBitmap.getHeight() * targetRatio);
                        int left = (wallpaperBitmap.getWidth() - cropWidth) / 2;
                        srcRect = new Rect(left, 0, left + cropWidth, wallpaperBitmap.getHeight());
                    }
                    else {
                        int cropHeight = Math.round(wallpaperBitmap.getWidth() / targetRatio);
                        int top = (wallpaperBitmap.getHeight() - cropHeight) / 2;
                        srcRect = new Rect(0, top, wallpaperBitmap.getWidth(), top + cropHeight);
                    }
                    canvas.drawBitmap(wallpaperBitmap, srcRect, new Rect(0, 0, outputWidth, outputHeight), paint);
                }
                else {
                    float targetSize = outputHeight * scale;
                    float centerX = (outputWidth - targetSize) * 0.5f;
                    float centerY = (outputHeight - targetSize) * 0.5f;
                    Rect srcRect = new Rect(0, 0, wallpaperBitmap.getWidth(), wallpaperBitmap.getHeight());
                    RectF dstRect = new RectF(centerX, centerY, centerX + targetSize, centerY + targetSize);
                    canvas.drawBitmap(wallpaperBitmap, srcRect, dstRect, paint);
                }
                wallpaperBitmap.recycle();
            }

            File output = new File(container.getRootDir(), ".cache/wallpaper.bmp");
            File dir = output.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            return MSBitmap.create(outputBitmap, output);
        }
        finally {
            if (custom != null) custom.recycle();
            outputBitmap.recycle();
        }
    }

    public static File getUserWallpaperFile(Container container) {
        return new File(container.getRootDir(), ".config/user-wallpaper.png");
    }

    public static Bitmap decodeUserWallpaper(File file, int maxEdge) {
        if (file == null || !file.isFile()) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = WallpaperSizing.sampleSize(options.outWidth, options.outHeight, maxEdge);
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getPath(), options);
    }

    /** Commit an already validated cache image without following the active xuser link. */
    public static boolean installUserWallpaper(File staged, Container container) {
        File target = getUserWallpaperFile(container);
        File dir = target.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        android.util.AtomicFile file = new android.util.AtomicFile(target);
        FileOutputStream output = null;
        try (FileInputStream input = new FileInputStream(staged)) {
            output = file.startWrite();
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            file.finishWrite(output);
            return true;
        }
        catch (IOException e) {
            file.failWrite(output);
            return false;
        }
    }
}
