package xyz.uwutils.runtime;

import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.util.ResourceLocation;

/**
 * Serves the payload's assets (fonts, icons) from the injected class loader's
 * in-memory JAR so injected clients get the same resource view as a mods-folder
 * install. Resource lookups travel through Minecraft's resource manager.
 */
final class RuntimeResourcePack implements IResourcePack {
    static final String DOMAIN = "uwutils";

    static void install() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null || mc.getResourceManager() == null) {
                return;
            }
            if (!(mc.getResourceManager() instanceof SimpleReloadableResourceManager)) {
                return;
            }
            SimpleReloadableResourceManager manager =
                    (SimpleReloadableResourceManager) mc.getResourceManager();
            manager.reloadResourcePack(new RuntimeResourcePack());
        } catch (Throwable throwable) {
            RuntimeLog.failure("resource pack install", throwable);
        }
    }

    private static String resourcePath(ResourceLocation location) {
        return "assets/" + location.getResourceDomain() + "/" + location.getResourcePath();
    }

    @Override
    public boolean resourceExists(ResourceLocation location) {
        if (location == null || !DOMAIN.equals(location.getResourceDomain())) {
            return false;
        }
        return RuntimeResourcePack.class.getClassLoader()
                .getResource(resourcePath(location)) != null;
    }

    @Override
    public InputStream getInputStream(ResourceLocation location) throws IOException {
        if (location == null || !DOMAIN.equals(location.getResourceDomain())) {
            throw new FileNotFoundException(String.valueOf(location));
        }
        InputStream stream = RuntimeResourcePack.class.getClassLoader()
                .getResourceAsStream(resourcePath(location));
        if (stream == null) {
            throw new FileNotFoundException(resourcePath(location));
        }
        return stream;
    }

    @Override
    public Set<String> getResourceDomains() {
        return Collections.singleton(DOMAIN);
    }

    @Override
    public BufferedImage getPackImage() throws IOException {
        throw new IOException("no pack image");
    }

    @Override
    public IMetadataSection getPackMetadata(IMetadataSerializer serializer, String section)
            throws IOException {
        return null;
    }

    @Override
    public String getPackName() {
        return "uwutils-runtime";
    }
}
