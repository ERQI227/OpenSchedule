# OpenSchedule Release R8 / ProGuard 规则

# 1. kotlinx.serialization 保留规则（防止 JSON 编解码与拾光适配器反序列化失败）
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.openschedule.**$$serializer { *; }
-keepclassmembers class io.github.openschedule.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.openschedule.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class ** { *; }

# 2. Room 数据库实体、关系映射与生成类
-keep class io.github.openschedule.core.database.entity.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# 3. 广播接收器与系统反射入口
-keep public class io.github.openschedule.reminder.CourseReminderReceiver { *; }
