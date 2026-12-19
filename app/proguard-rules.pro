# SMBJ dispatches disconnect events by reading MBassador annotations at runtime.
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}
# MBassador builds handler invocations and dispatchers via reflective constructors.
-keep class net.engio.mbassy.** { *; }
-keep interface net.engio.mbassy.** { *; }

# Android's SMB client uses NTLM or anonymous sessions. SMBJ's desktop-only
# SPNEGO implementation refers to the Java SE Kerberos API.
-dontwarn org.ietf.jgss.**
# SMBJ uses plain MBassador event handlers with no Java EE expression filters.
-dontwarn javax.el.**
