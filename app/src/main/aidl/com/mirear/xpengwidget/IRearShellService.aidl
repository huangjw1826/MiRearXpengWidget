package com.mirear.xpengwidget;

interface IRearShellService {
    void destroy() = 16777114;
    String launchAndMoveToDisplay(String componentFlatName, int displayId, boolean allowPackageFallback) = 1;
    String execShell(String command) = 2;
}
