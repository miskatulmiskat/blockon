# BlockOn release rules. Manifest components (activities, accessibility
# service, device-admin receiver, FileProvider) are kept by AAPT/R8
# automatically; no reflection or serialization of app classes is used
# (JSON is parsed by hand), so no broad keep is needed.
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes *Annotation*
# Accessibility service + device admin are also referenced by class
# name from system settings; keep them explicit.
-keep class com.miskatul.blockon.BlockOnAccessibilityService { *; }
-keep class com.miskatul.blockon.BlockOnDeviceAdminReceiver { *; }
-keep class com.miskatul.blockon.MainActivity { *; }
-keep class com.miskatul.blockon.ui.TableTimerActivity { *; }
-dontwarn org.jetbrains.annotations.**
