# Release rules (F2 T6). kotlinx.serialization and Ktor jars carry their own R8 rules; these cover the app's DTOs.

# kotlinx.serialization: keep the generated serializers of the app's @Serializable classes (API and sync DTOs).
-keepclassmembers @kotlinx.serialization.Serializable class com.luminesway.infinityclinic.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.luminesway.infinityclinic.**$$serializer { *; }

# Stack traces in crash reports keep their line numbers, under a neutral file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
