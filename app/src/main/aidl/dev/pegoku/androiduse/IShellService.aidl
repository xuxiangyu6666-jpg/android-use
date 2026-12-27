package dev.pegoku.androiduse;

import android.view.Surface;
import dev.pegoku.androiduse.IScriptHost;

interface IShellService {
    // Reserved by Shizuku for tearing down the user service.
    void destroy() = 16777114;

    // Runs `sh -c command` as the shell user. Returns "<exitCode>\n<stdout+stderr>", output truncated.
    String run(String command, long timeoutMs) = 1;

    // Runs `sh -c command` and streams its raw stdout through the returned pipe.
    ParcelFileDescriptor stream(String command) = 2;

    // Active-window hierarchy as uiautomator-style XML, or null if UiAutomation is unavailable.
    ParcelFileDescriptor dumpUi(int displayId) = 3;

    // Waits until no accessibility events arrive for idleMs (bounded by timeoutMs). False on timeout or failure.
    boolean waitForIdle(long idleMs, long timeoutMs) = 4;

    // Injects a tap, or a long press when durationMs > 0. False when injection is unavailable.
    boolean tap(int displayId, int x, int y, long durationMs) = 5;

    boolean swipe(int displayId, int x1, int y1, int x2, int y2, long durationMs) = 6;

    boolean key(int displayId, int keyCode) = 7;

    // Sets (or appends to) the text of the focused editable node. False if there is none or it refused.
    boolean setText(int displayId, String text, boolean append) = 8;

    // Runs a program directly (no shell parsing). Same "<exitCode>\n<output>" format as run().
    String exec(in String[] argv, long timeoutMs) = 9;
    String script(String command, long timeoutMs, IScriptHost host) = 10;
    int createDesktop(in Surface surface, int width, int height, int density, boolean allowLocked) = 11;
    void releaseDesktop() = 12;
    String readEditor(int displayId, String expectedPackage, int offset) = 13;
    // Perform a vertical control action only on the validated virtual display.
    int scrollNode(int displayId, String pkg, int left, int top, int right, int bottom, boolean down, boolean exact) = 14;
}
