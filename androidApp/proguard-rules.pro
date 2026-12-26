# Crashlytics needs them to show a line of our code (docs/RELEASE.md).
-keepattributes SourceFile,LineNumberTable

# A report of a crash has the name of the error as a text, and the console cannot translate a short name there (spec 004, FR-29).
-keepnames class * extends java.lang.Throwable
