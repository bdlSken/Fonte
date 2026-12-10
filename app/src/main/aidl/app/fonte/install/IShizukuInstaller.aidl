package app.fonte.install;

import android.os.ParcelFileDescriptor;

interface IShizukuInstaller {
    void destroy() = 16777114;
    String install(in ParcelFileDescriptor apk, long size, String installerPackage, int userId) = 1;
}
