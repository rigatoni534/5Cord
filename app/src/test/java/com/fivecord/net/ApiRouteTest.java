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

    @Test public void reactionsShareOneBucket() {
        String a = Api.routeKey("PUT", "/channels/123456789012345678/messages/987654321098765432/reactions/%F0%9F%91%8D/@me");
        String b = Api.routeKey("PUT", "/channels/123456789012345678/messages/987654321098765433/reactions/pepe%3A123456789012345678/@me");
        assertEquals("PUT /channels/123456789012345678/messages/:id/reactions/:emoji/@me", a);
        assertEquals(a, b);
    }
}
