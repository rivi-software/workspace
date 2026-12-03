# kotlinx.serialization: the plugin generates each class's serializer, which R8 must keep with the companion that
# hands it out. The library ships rules for the common cases; these cover the app's and the kit's own classes, which
# are reached through `serializer()` and the navigation routes' types.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,InnerClasses,Signature

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
