package io.paysentinel.reliability;

import static org.assertj.core.api.Assertions.*;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

class WebhookDestinationTest {
    @Test
    void rejectsInternalAndMetadataAddressesBeforeAConnection() throws Exception {
        for (String address : new String[] {
                "127.0.0.1", "10.2.3.4", "172.16.0.2", "192.168.1.1",
                "169.254.169.254", "100.100.100.200", "198.19.1.1", "0.1.2.3",
                "::1", "fc00::1", "fe80::1"}) {
            assertThat(WebhookService.isPublicAddress(InetAddress.getByName(address)))
                    .as(address).isFalse();
        }
        assertThat(WebhookService.isPublicAddress(InetAddress.getByName("8.8.8.8")))
                .isTrue();
        assertThat(WebhookService.isPublicAddress(InetAddress.getByName("2606:4700:4700::1111")))
                .isTrue();
    }

    @Test
    void clientResolverUsesOnlyTheAddressThatWasValidated() throws Exception {
        var approved = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
        var destination = new WebhookService.ResolvedDestination(
                URI.create("https://hooks.example.test/callback"), new InetAddress[] {approved});
        var resolver = WebhookDeliveryWorker.pinnedResolver(destination);
        assertThat(resolver.resolve("hooks.example.test")).containsExactly(approved);
        assertThatThrownBy(() -> resolver.resolve("metadata.google.internal"))
                .isInstanceOf(UnknownHostException.class);
        resolver.resolve("hooks.example.test")[0] = InetAddress.getLoopbackAddress();
        assertThat(resolver.resolve("hooks.example.test")).containsExactly(approved);
    }
}
