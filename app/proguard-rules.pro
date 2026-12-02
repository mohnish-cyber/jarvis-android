# JARVIS Android ProGuard Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.jarvis.core.domain.model.** { *; }
-keep class com.jarvis.core.data.db.entity.** { *; }
-keep class org.vosk.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class com.google.mlkit.** { *; }
