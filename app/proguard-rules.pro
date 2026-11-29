# 方寸音乐 R8 保留规则（0.6.0 全火力优化）
# 原则：激进压缩 + 对反射/序列化/媒体兼容层保守保留，确保运行时零风险

# --- 应用自身 ---
# Song 通过 Bundle/Intent 以 Serializable 传递，保留字段避免序列化失效
# 0.10.1 修正：包名 0.8.0 起改为 com.fangcun.music，旧规则 com.devtools.watchmusic.*
# 已失配失效（等于没保护），恢复 R8 压缩前必须改回真实包名。
-keep class com.fangcun.music.model.** { *; }

# --- AndroidX Media / MediaSession 兼容层（通知栏与蓝牙媒体控制依赖反射回调） ---
-keep class android.support.v4.media.** { *; }
-keep class androidx.media.** { *; }

# --- 混淆通用属性 ---
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod

# Parcelable/Serializable 语义保护
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
