# Keep only class names for stack traces, allow member obfuscation
-keepnames class com.klaviyo.inbox.**

# Keep ContentProvider for auto-registration
-keep class com.klaviyo.inbox.InboxInitProvider

# Keeps the no-arg constructor of Room's generated inbox database, which Room creates by
# reflection. Without it, AGP 9 minified builds fail to open the inbox database with
# NoSuchMethodException: com.klaviyo.inbox.InboxDatabase_Impl.<init> [] and store no messages.
-keep class com.klaviyo.inbox.InboxDatabase_Impl { <init>(); }
