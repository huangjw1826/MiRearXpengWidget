package com.mirear.xpengwidget;

interface IRearShellService {
    void destroy() = 16777114;
    String launchAndMoveToDisplay(int displayId) = 1;
    String[] listCardCandidates() = 2;
    boolean restoreRearTask(int displayId, int taskId) = 3;
    boolean watchRear(int displayId, int taskId) = 4;
    void stopWatching(int taskId) = 5;
}
