package com.ghosttap.shizuku;

interface IShizukuShellService {
    void destroy() = 16777114;
    String runReadOnly(String commandId) = 1;
    String runWriteOperation(String operationId, String packageName, String permissionName) = 2;
    String runShellCommand(String command) = 3;
}
