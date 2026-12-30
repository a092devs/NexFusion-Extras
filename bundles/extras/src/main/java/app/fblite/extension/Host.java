package app.fblite.extension;

/**
 * Access to the patched app, for the Facebook Lite extension code ported to NexFusion.
 *
 * In the Morphe build the extension classes live in the app's primary dex, so
 * {@code Foo.class.getClassLoader()} can load the app's own classes. In NexFusion a bundle is
 * loaded by its own class loader, which cannot see the app. The NexFusion patches fill this class
 * in before any extension code runs, and the extension resolves app classes through
 * {@link #appClassLoader()} instead.
 */
public final class Host {
    private static volatile ClassLoader appClassLoader;
    private static volatile String dataDir;

    private Host() {
    }

    public static void init(ClassLoader classLoader, String appDataDir) {
        appClassLoader = classLoader;
        dataDir = appDataDir;
    }

    /** The patched app's ClassLoader. */
    public static ClassLoader appClassLoader() {
        ClassLoader loader = appClassLoader;
        if (loader == null) throw new IllegalStateException("Facebook Lite extension used before host init");
        return loader;
    }

    /** {@code ApplicationInfo.dataDir} of the patched app, or null before init. */
    public static String dataDir() {
        return dataDir;
    }
}
