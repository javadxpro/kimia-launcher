package android.content;

/**
 * TEST-ONLY shim of android.content.ComponentName for JVM logic tests.
 * Mirrors the parts of the framework class used by the launcher's pure code:
 * flatten/unflatten, equality, hashing. NOT included in the APK.
 */
public final class ComponentName implements Cloneable, Comparable<ComponentName> {
    private final String mPackage;
    private final String mClass;

    public ComponentName(String pkg, String cls) {
        if (pkg == null) throw new NullPointerException("package name is null");
        if (cls == null) throw new NullPointerException("class name is null");
        mPackage = pkg;
        mClass = cls;
    }

    public static ComponentName unflattenFromString(String str) {
        int sep = str.indexOf('/');
        if (sep < 0 || (sep + 1) >= str.length()) return null;
        String pkg = str.substring(0, sep);
        String cls = str.substring(sep + 1);
        if (cls.length() > 0 && cls.charAt(0) == '.') {
            cls = pkg + cls;
        }
        return new ComponentName(pkg, cls);
    }

    public String flattenToString() {
        return mPackage + "/" + mClass;
    }

    public String getPackageName() {
        return mPackage;
    }

    public String getClassName() {
        return mClass;
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (obj == null || obj.getClass() != getClass()) return false;
        ComponentName other = (ComponentName) obj;
        return mPackage.equals(other.mPackage) && mClass.equals(other.mClass);
    }

    @Override
    public int hashCode() {
        return 31 * mPackage.hashCode() + mClass.hashCode();
    }

    @Override
    public int compareTo(ComponentName other) {
        int cmp = mPackage.compareTo(other.mPackage);
        if (cmp != 0) return cmp;
        return mClass.compareTo(other.mClass);
    }

    @Override
    public String toString() {
        return "ComponentName{" + mPackage + "/" + mClass + "}";
    }
}
