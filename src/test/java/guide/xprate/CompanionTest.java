package guide.xprate;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class CompanionTest
{
    @Test
    public void originalExports() throws Exception
    {
        SnapshotCheck.original();
    }

    @Test
    public void bankAndSession() throws Exception
    {
        Files.createDirectories(Path.of("build"));
        AdventureCheck.run(null);
    }

    @Test
    public void pluginLifecycle() throws Exception
    {
        Files.createDirectories(Path.of("build"));
        LifecycleCheck.run();
    }

    @Test
    public void automaticExports() throws Exception
    {
        Files.createDirectories(Path.of("build"));
        LifecycleCheck.automatic();
    }

    @Test
    public void registerWithoutLaunchingClient() throws Exception
    {
        Review.main(new String[0]);
    }
}
