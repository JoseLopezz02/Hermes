package com.github.joselopezz02.gateway.util;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;


import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import com.github.joselopezz02.gateway.exception.BadRequestException;
import jakarta.servlet.http.HttpServletRequest;


public class IpAddressUtil {

    public static MessageResolver messageResolver;

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String REAL_IP = "X-Real-IP";

    // No leading zeros: Java reads "010.0.0.1" as a host name, not a literal, and would look it up.
    private static final Pattern IPV4 = Pattern.compile(
            "^((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])$");
    // Only hex digits, colons and dots: such a string is parsed as a literal, never looked up in DNS.
    private static final Pattern IPV6_CHARS = Pattern.compile("^[0-9a-fA-F:.]+$");

    public static String getClientIpAddressOrError(HttpServletRequest request) {
        String ipAddress = getClientIpAddress(request);
        if ("unknown".equals(ipAddress)) {
            throw new BadRequestException(messageResolver.getMessage("error.invalid.ip.address"));
        }
        return ipAddress;
    }

    /**
     * @return the client's IP address, or "unknown" if it cannot be determined
     */
    public static String getClientIpAddress(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }

        String peer = request.getRemoteAddr();
        if (!isValidIpAddress(peer)) {
            return "unknown";
        }
        if (isNotTrustedProxy(peer)) {
            return peer;
        }

        String forwarded = request.getHeader(FORWARDED_FOR);
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            String client = null;
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!isValidIpAddress(hop)) {
                    break;
                }
                client = hop;
                if (isNotTrustedProxy(hop)) {
                    return hop;
                }
            }
            // Every entry is one of ours (a private network, as in dev): the leftmost is the client.
            if (client != null) {
                return client;
            }
        }

        String realIp = request.getHeader(REAL_IP);
        if (realIp != null && isValidIpAddress(realIp.trim())) {
            return realIp.trim();
        }

        return peer;
    }

    /**
     * Validates if the given string is an IPv4 or IPv6 address literal.
     */
    public static boolean isValidIpAddress(String ip) {
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            return false;
        }

        if (IPV4.matcher(ip).matches()) {
            return true;
        }

        return ip.contains(":") && IPV6_CHARS.matcher(ip).matches() && parse(ip) != null;
    }

    /**
     * Loopback, private (10/8, 172.16/12, 192.168/16, fc00::/7) or link-local: our own network.
     */
    static boolean isNotTrustedProxy(String ip) {
        InetAddress address = parse(ip);
        if (address == null) {
            return true;
        }

        if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
            return false;
        }

        return !(address instanceof Inet6Address) || (address.getAddress()[0] & 0xfe) != 0xfc;
    }

    // Only called on strings that already passed the literal checks, so no lookup happens.
    private static InetAddress parse(String ip) {
        try {
            return InetAddress.getByName(ip);
        } catch (UnknownHostException e) {
            return null;
        }
    }
}
