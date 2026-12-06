package com.ghosttap.shizuku;

interface IShizukuShellService {
    void destroy() = 16777114;
    String runReadOnly(String commandId) = 1;
}
