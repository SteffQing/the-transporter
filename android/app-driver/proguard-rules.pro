# kotlinx.serialization: keep generated serializers
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class ng.transporter.**$$serializer { *; }
-keepclassmembers class ng.transporter.** { *** Companion; }
-keepclasseswithmembers class ng.transporter.** { kotlinx.serialization.KSerializer serializer(...); }

# Retrofit interfaces
-keep,allowobfuscation interface ng.transporter.core.network.TransporterApi
