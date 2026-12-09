# WorkManager's Room database is created by reflection.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# No line numbers or source file names in release builds' stack traces.
-renamesourcefileattribute SourceFile
