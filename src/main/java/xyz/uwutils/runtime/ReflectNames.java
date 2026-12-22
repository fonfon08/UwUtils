package xyz.uwutils.runtime;

/**
 * Public bridge so reflected member lookups can honour the active runtime
 * namespace. Payload code compiled against Forge passes SRG (or MCP) names to
 * reflection; on obfuscated or named runtimes those names do not exist on the
 * loaded classes, so each candidate list is expanded with the mapped runtime
 * names before any lookup runs.
 */
public final class ReflectNames {
    private ReflectNames() {
    }

    public static String[] expand(Class<?> owner, String... names) {
        return Mappings.expandNames(owner, names);
    }
}
