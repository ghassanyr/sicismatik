# The app itself does not rely on reflection, but Credential Manager finds its Google Play side by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
