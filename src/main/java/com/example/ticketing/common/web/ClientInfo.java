package com.example.ticketing.common.web;

/** Where a request came from. Both values are null outside of a request, for example in a scheduled job. */
public record ClientInfo(String ip, String userAgent) {

    static final ClientInfo NONE = new ClientInfo(null, null);
}
