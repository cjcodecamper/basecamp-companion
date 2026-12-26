package guide.xprate;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Optional isolated development preview, never packaged with the plugin. */
public final class Review
{
    @SuppressWarnings("unchecked") // RuneLite accepts a generic plugin class vararg.
    public static void main(String[] args) throws Exception
    {
        ExternalPluginManager.loadBuiltin(XpRatePlugin.class);
        if (args.length == 1 && "--preview".equals(args[0]))
        {
            RuneLite.main(new String[]{"--developer-mode", "--disable-telemetry"});
        }
        else
        {
            System.out.println("RuneLite accepted the built-in plugin class for review. No client was started.");
        }
    }
}
