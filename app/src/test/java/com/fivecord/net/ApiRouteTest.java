package com.fivecord.net;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ApiRouteTest {
    @Test public void majorParamsKeptOthersCollapsed() {
        assertEquals("POST /channels/123456789012345678/messages",
                Api.routeKey("POST", "/channels/123456789012345678/messages"));
        assertEquals("DELETE /channels/123456789012345678/messages/:id",
                Api.routeKey("DELETE", "/channels/123456789012345678/messages/987654321098765432"));
        assertEquals("GET /channels/123456789012345678/messages",
                Api.routeKey("GET", "/channels/123456789012345678/messages?limit=50&before=987654321098765432"));
        assertEquals("GET /users/@me", Api.routeKey("GET", "/users/@me"));
    }
}
