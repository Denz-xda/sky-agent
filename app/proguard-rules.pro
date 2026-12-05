# Sky Agent's own classes are referenced from the manifest, WorkManager
# and Compose; keep them wholesale (the app is small) and let R8 shrink
# the libraries.
-keep class id.sky70.skyagent.** { *; }
-keepclassmembers class id.sky70.skyagent.** { *; }
