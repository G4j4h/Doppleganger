# kotlinx.serialization rules are bundled via consumer proguard files;
# keep AIDL generated interfaces & DeviceAdminReceiver entrypoints explicit if needed.
-keep class com.doppelganger.clone.sandbox.CloneAdminReceiver { *; }
