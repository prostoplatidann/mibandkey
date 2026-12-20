# Shizuku starts the user service by class name (ComponentName) and looks up AIDL stubs
# by their raw names, so release shrinking must keep them verbatim.
-keep class ru.meshup.bandkey.ShizukuShellService { *; }
-keep class ru.meshup.bandkey.IMeshupShell { *; }
-keep class ru.meshup.bandkey.IMeshupShell$Stub { *; }
-keep class ru.meshup.bandkey.IMeshupShell$Stub$Proxy { *; }
-keep class rikka.shizuku.ShizukuProvider { *; }