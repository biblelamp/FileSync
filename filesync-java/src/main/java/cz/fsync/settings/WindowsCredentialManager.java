package cz.fsync.settings;

import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import com.sun.jna.Memory;

import java.nio.charset.StandardCharsets;

public class WindowsCredentialManager {

    private static final int CRED_TYPE_GENERIC = 1;
    private static final int CRED_PERSIST_LOCAL_MACHINE = 2;
    private static final int ERROR_NOT_FOUND = 1168;

    public boolean isSupported() {
        String osName = System.getProperty("os.name", "").toLowerCase();
        return osName.startsWith("windows");
    }

    public void save(String target, String password) {
        if (!isSupported()) {
            throw new IllegalStateException("Windows Credential Manager is not supported");
        }

        if (password == null || password.isEmpty()) {
            delete(target);
            return;
        }

        byte[] secret = password.getBytes(StandardCharsets.UTF_8);
        Memory credentialBlob = new Memory(secret.length);
        credentialBlob.write(0, secret, 0, secret.length);

        Credential credential = new Credential();
        credential.Flags = 0;
        credential.Type = CRED_TYPE_GENERIC;
        credential.TargetName = new WString(target);
        credential.Comment = new WString("FileSync SSH password");
        credential.CredentialBlobSize = secret.length;
        credential.CredentialBlob = credentialBlob;
        credential.Persist = CRED_PERSIST_LOCAL_MACHINE;
        credential.UserName = new WString(System.getProperty("user.name", ""));
        credential.write();

        if (!CredentialAdvapi32.INSTANCE.CredWriteW(credential, 0)) {
            int error = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetLastError();
            throw new IllegalStateException(
                    "Could not save credential in Windows Credential Manager (error " + error + ")");
        }
    }

    public String load(String target) {
        if (!isSupported()) {
            return null;
        }

        PointerByReference credentialPointer = new PointerByReference();
        if (!CredentialAdvapi32.INSTANCE.CredReadW(
                target, CRED_TYPE_GENERIC, 0, credentialPointer)) {
            int error = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetLastError();
            if (error == ERROR_NOT_FOUND) {
                return null;
            }
            throw new IllegalStateException(
                    "Could not read credential from Windows Credential Manager (error " + error + ")");
        }

        try {
            Credential credential = new Credential(credentialPointer.getValue());
            credential.read();
            if (credential.CredentialBlob == null || credential.CredentialBlobSize <= 0) {
                return null;
            }
            byte[] secret = credential.CredentialBlob.getByteArray(
                    0, credential.CredentialBlobSize);
            return new String(secret, StandardCharsets.UTF_8);
        } finally {
            CredentialAdvapi32.INSTANCE.CredFree(credentialPointer.getValue());
        }
    }

    public void delete(String target) {
        if (!isSupported()) {
            return;
        }
        CredentialAdvapi32.INSTANCE.CredDeleteW(target, CRED_TYPE_GENERIC, 0);
    }

    private interface CredentialAdvapi32 extends StdCallLibrary {
        CredentialAdvapi32 INSTANCE = com.sun.jna.Native.load(
                "Advapi32",
                CredentialAdvapi32.class,
                W32APIOptions.DEFAULT_OPTIONS);

        boolean CredWriteW(Credential credential, int flags);

        boolean CredReadW(
                String targetName,
                int type,
                int flags,
                PointerByReference credential);

        boolean CredDeleteW(String targetName, int type, int flags);

        void CredFree(Pointer credential);
    }

    public static class Credential extends Structure {
        public int Flags;
        public int Type;
        public WString TargetName;
        public WString Comment;
        public WinBase.FILETIME LastWritten;
        public int CredentialBlobSize;
        public Pointer CredentialBlob;
        public int Persist;
        public int AttributeCount;
        public Pointer Attributes;
        public WString TargetAlias;
        public WString UserName;

        public Credential() {
        }

        public Credential(Pointer pointer) {
            super(pointer);
        }

        @Override
        protected java.util.List<String> getFieldOrder() {
            return java.util.List.of(
                    "Flags",
                    "Type",
                    "TargetName",
                    "Comment",
                    "LastWritten",
                    "CredentialBlobSize",
                    "CredentialBlob",
                    "Persist",
                    "AttributeCount",
                    "Attributes",
                    "TargetAlias",
                    "UserName");
        }
    }
}
