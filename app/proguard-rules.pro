# No reflection anywhere in the app; default optimisation rules are sufficient.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); }
# Keep readable names so the baseline profile's package wildcards match the shipped dex
# (still shrunk and optimised).
-dontobfuscate
