package se.rocketscien.mcp.springdependencymcpserver.analysis.model;

/**
 * A nested type: listed, not introspected.
 *
 * @param name  simple name
 * @param kind  class, record, interface, enum or annotation
 * @param fqdn  binary name to pass to {@code introspect} to get its details
 */
public record InnerTypeInfo(String name, String kind, String fqdn) {
}
