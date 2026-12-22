package forge.gamemodes.net.server;

import forge.gamemodes.net.server.FServerManager.AdapterAddress;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The order and names of the addresses offered to other players, on adapters as Windows names them. */
public class LocalAddressesTest {
    private static final AdapterAddress CARD = new AdapterAddress("eth3", "Realtek PCIe GbE Family Controller", "192.168.0.10");
    private static final AdapterAddress TAILSCALE = new AdapterAddress("net7", "Tailscale Tunnel", "100.101.102.103");
    private static final AdapterAddress VIRTUALBOX = new AdapterAddress("eth1", "VirtualBox Host-Only Ethernet Adapter", "192.168.56.1");
    private static final AdapterAddress HYPER_V = new AdapterAddress("eth9", "Hyper-V Virtual Ethernet Adapter", "172.20.0.1");
    private static final AdapterAddress RADMIN = new AdapterAddress("eth5", "Famatech Radmin VPN Ethernet Adapter", "26.1.2.3");

    @Test
    public void localNetworkThenTailscaleThenVirtualAdapters() {
        assertThat(FServerManager.orderAddresses(List.of(VIRTUALBOX, HYPER_V, RADMIN, TAILSCALE, CARD), CARD.ip()))
                .containsExactly(
                        Map.entry("Ethernet", CARD.ip()),
                        Map.entry("Tailscale", TAILSCALE.ip()),
                        Map.entry("Radmin VPN", RADMIN.ip()),
                        Map.entry("Hyper-V Virtual Ethernet Adapter", HYPER_V.ip()),
                        Map.entry("VirtualBox Host-Only Ethernet Adapter", VIRTUALBOX.ip()));
    }

    @Test
    public void localNetworkStaysFirstBehindATailscaleExitNode() {
        assertThat(FServerManager.orderAddresses(List.of(TAILSCALE, VIRTUALBOX, CARD), TAILSCALE.ip()).values())
                .containsExactly(CARD.ip(), TAILSCALE.ip(), VIRTUALBOX.ip());
    }

    @Test
    public void hyperVSwitchThatHoldsTheRealAddressIsTheLocalNetwork() {
        assertThat(FServerManager.orderAddresses(List.of(TAILSCALE, VIRTUALBOX, HYPER_V), HYPER_V.ip()).values())
                .containsExactly(HYPER_V.ip(), TAILSCALE.ip(), VIRTUALBOX.ip());
    }

    @Test
    public void twoCardsOfOneKindAreBothListed() {
        final AdapterAddress second = new AdapterAddress("eth4", "Intel(R) Ethernet Controller", "10.0.0.5");
        assertThat(FServerManager.orderAddresses(List.of(second, CARD), CARD.ip()))
                .containsExactly(Map.entry("Ethernet", CARD.ip()), java.util.Map.entry("Ethernet 2", second.ip()));
    }
}
