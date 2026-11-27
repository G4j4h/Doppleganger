# kotlinx.serialization rules are bundled via consumer proguard files;
# keep AIDL generated interfaces & DeviceAdminReceiver entrypoints explicit.
-keep class com.doppelganger.clone.sandbox.CloneAdminReceiver { *; }
-keep class com.doppelganger.clone.sandbox.ICloneAgentService { *; }
-keep class com.doppelganger.clone.sandbox.ICloneAgentService$* { *; }
-keep class com.doppelganger.clone.sandbox.ICloneBridgeCallback { *; }
-keep class com.doppelganger.clone.sandbox.ICloneBridgeCallback$* { *; }
