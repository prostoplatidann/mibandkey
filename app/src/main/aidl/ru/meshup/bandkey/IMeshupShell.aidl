package ru.meshup.bandkey;

/**
 * Runs inside the Shizuku user service with the shell (ADB) identity, where the
 * Mi Fitness folder under /sdcard/Android/data is readable.
 */
interface IMeshupShell {
    String[] scanFiles();
    String[] authKeyContexts(String path, int radius);
}