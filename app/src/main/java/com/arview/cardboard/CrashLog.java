package com.arview.cardboard;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saves the most recent uncaught Java exception so it can be shown in the menu
 * on the next launch. This is a safety net for debugging builds where no adb
 * logcat is available.
 */
public final class CrashLog {
    private static final String TAG = "ARViewCrash";
    private static final String FILE_NAME = "last_crash.txt";
    private static final int MAX_CHARS = 4000;

    private CrashLog() {
    }

    public static void install(final Context context) {
        final Context appContext = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable throwable) {
                save(appContext, thread, throwable);
                if (previous != null) {
                    previous.uncaughtException(thread, throwable);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
    }

    private static void save(Context context, Thread thread, Throwable throwable) {
        try {
            StringWriter stringWriter = new StringWriter();
            PrintWriter writer = new PrintWriter(stringWriter);
            writer.println("Time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date()));
            writer.println("Thread: " + thread.getName());
            throwable.printStackTrace(writer);
            writer.flush();
            String text = stringWriter.toString();
            if (text.length() > MAX_CHARS) {
                text = text.substring(0, MAX_CHARS) + "\n...";
            }
            File file = new File(context.getFilesDir(), FILE_NAME);
            FileOutputStream output = new FileOutputStream(file);
            try {
                output.write(text.getBytes(StandardCharsets.UTF_8));
            } finally {
                output.close();
            }
        } catch (Throwable t) {
            Log.e(TAG, "Could not save crash log", t);
        }
    }

    public static String read(Context context) {
        try {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (!file.exists() || file.length() == 0) {
                return null;
            }
            byte[] data = new byte[(int) file.length()];
            java.io.FileInputStream input = new java.io.FileInputStream(file);
            try {
                int offset = 0;
                int read;
                while (offset < data.length
                        && (read = input.read(data, offset, data.length - offset)) > 0) {
                    offset += read;
                }
            } finally {
                input.close();
            }
            return new String(data, StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return null;
        }
    }

    public static void clear(Context context) {
        //noinspection ResultOfMethodCallIgnored
        new File(context.getFilesDir(), FILE_NAME).delete();
    }
}
