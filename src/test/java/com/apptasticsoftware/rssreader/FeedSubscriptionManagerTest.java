package com.apptasticsoftware.rssreader;

import com.apptasticsoftware.rssreader.internal.ItemImpl;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

class FeedSubscriptionManagerTest {

    private static final String FEED_1_URL = "https://example.com/feed1.xml";
    private static final String FEED_2_URL = "https://example.com/feed2.xml";

    private static String buildFeed(String... itemGuids) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
          .append("<rss version=\"2.0\">\n")
          .append("<channel>\n")
          .append("<title>Test Feed</title>\n")
          .append("<description>Test Description</description>\n")
          .append("<link>https://example.com/</link>\n");
        for (int i = 0; i < itemGuids.length; i++) {
            String guid = itemGuids[i];
            sb.append("<item>\n")
              .append("<guid>").append(guid).append("</guid>\n")
              .append("<title>Item ").append(i + 1).append("</title>\n")
              .append("<link>https://example.com/item/").append(guid).append("</link>\n")
              .append("</item>\n");
        }
        sb.append("</channel>\n")
          .append("</rss>\n");
        return sb.toString();
    }

    private static CompletableFuture<?> createMockResponse(String response) {
        var httpResponse = mock(HttpResponse.class);
        doReturn(URI.create("https://www.site.com/feed")).when(httpResponse).uri();
        InputStream responseStream = new ByteArrayInputStream(response.getBytes());
        doReturn(responseStream).when(httpResponse).body();
        HttpHeaders httpHeaders = HttpHeaders.of(new HashMap<>(), (a, b) -> true);
        doReturn(httpHeaders).when(httpResponse).headers();
        return CompletableFuture.completedFuture(httpResponse);
    }

    private static Item createItem(String guid, String link) {
        Item item = new ItemImpl(new DateTime());
        if (guid != null) {
            item.setGuid(guid);
        }
        if (link != null) {
            item.setLink(link);
        }
        return item;
    }

    @Test
    void addAndRemoveSubscription() {
        var manager = new FeedSubscriptionManager();

        assertTrue(manager.addSubscription(FEED_1_URL));
        assertTrue(manager.isSubscribed(FEED_1_URL));
        assertThat(manager.getSubscriptions()).containsExactly(FEED_1_URL);

        assertFalse(manager.addSubscription(FEED_1_URL));

        assertTrue(manager.removeSubscription(FEED_1_URL));
        assertFalse(manager.isSubscribed(FEED_1_URL));
        assertFalse(manager.removeSubscription(FEED_1_URL));
    }

    @Test
    void getSubscriptionsIsUnmodifiable() {
        var manager = new FeedSubscriptionManager();
        manager.addSubscription(FEED_1_URL);

        Set<String> subs = manager.getSubscriptions();
        assertThrows(UnsupportedOperationException.class, () -> subs.add(FEED_2_URL));
    }

    @Test
    void addNullSubscriptionThrows() {
        var manager = new FeedSubscriptionManager();
        assertThrows(NullPointerException.class, () -> manager.addSubscription(null));
        assertThrows(NullPointerException.class, () -> manager.removeSubscription(null));
        assertThrows(NullPointerException.class, () -> manager.isSubscribed(null));
    }

    @Test
    void constructorNullRssReaderThrows() {
        assertThrows(NullPointerException.class, () -> new FeedSubscriptionManager(null));
    }

    @Test
    void refreshReturnsAllItemsOnFirstCall() throws IOException {
        String feedXml = buildFeed("guid-1", "guid-2", "guid-3");
        var resp = createMockResponse(feedXml);

        RssReader readerMock = Mockito.spy(RssReader.class);
        doReturn(resp).when(readerMock).sendAsyncRequest(anyString());

        var manager = new FeedSubscriptionManager(readerMock);
        manager.addSubscription(FEED_1_URL);

        Set<Item> newItems = manager.refresh();

        assertThat(newItems).hasSize(3);
        List<String> guids = newItems.stream()
                .map(i -> i.getGuid().orElse(null))
                .toList();
        assertThat(guids).containsExactlyInAnyOrder("guid-1", "guid-2", "guid-3");
    }

    @Test
    void refreshIncrementalDetection() throws IOException {
        String xml1 = buildFeed("g1", "g2");
        String xml2 = buildFeed("g1", "g2", "g3", "g4");

        var resp1 = createMockResponse(xml1);
        var resp2 = createMockResponse(xml2);

        RssReader readerMock = Mockito.spy(RssReader.class);
        doReturn(resp1).doReturn(resp2).when(readerMock).sendAsyncRequest(anyString());

        var manager = new FeedSubscriptionManager(readerMock);
        manager.addSubscription(FEED_1_URL);

        Set<Item> first = manager.refresh();
        assertThat(first).hasSize(2);

        Set<Item> second = manager.refresh();
        assertThat(second).hasSize(2);
        List<String> secondGuids = second.stream()
                .map(i -> i.getGuid().orElse(null))
                .toList();
        assertThat(secondGuids).containsExactlyInAnyOrder("g3", "g4");
    }

    @Test
    void refreshEmptySubscriptions() throws IOException {
        var manager = new FeedSubscriptionManager();
        Set<Item> items = manager.refresh();
        assertThat(items).isEmpty();
    }

    @Test
    void clearSeenItemsForcesReDetection() throws IOException {
        String xml = buildFeed("g1", "g2");
        var resp1 = createMockResponse(xml);
        var resp2 = createMockResponse(xml);
        var resp3 = createMockResponse(xml);

        RssReader readerMock = Mockito.spy(RssReader.class);
        doReturn(resp1).doReturn(resp2).doReturn(resp3).when(readerMock).sendAsyncRequest(anyString());

        var manager = new FeedSubscriptionManager(readerMock);
        manager.addSubscription(FEED_1_URL);

        assertThat(manager.refresh()).hasSize(2);
        assertThat(manager.refresh()).isEmpty();

        manager.clearSeenItems();
        assertThat(manager.refresh()).hasSize(2);
    }

    @Test
    void getItemKeyUsesGuidFirst() {
        Item item = createItem("my-guid", "my-link");
        assertThat(FeedSubscriptionManager.getItemKey(item)).isEqualTo("my-guid");
    }

    @Test
    void getItemKeyFallsBackToLink() {
        Item item = createItem(null, "my-link");
        assertThat(FeedSubscriptionManager.getItemKey(item)).isEqualTo("my-link");
    }

    @Test
    void getItemKeyReturnsNullWhenNeitherGuidNorLink() {
        Item item = createItem(null, null);
        assertThat(FeedSubscriptionManager.getItemKey(item)).isNull();
    }

    @Test
    void multipleSubscriptionsRefresh() throws IOException {
        String xml1 = buildFeed("a1", "a2");
        String xml2 = buildFeed("b1", "b2");

        var respA = createMockResponse(xml1);
        var respB = createMockResponse(xml2);

        RssReader readerMock = Mockito.spy(RssReader.class);
        doReturn(respA).when(readerMock).sendAsyncRequest(FEED_1_URL);
        doReturn(respB).when(readerMock).sendAsyncRequest(FEED_2_URL);

        var manager = new FeedSubscriptionManager(readerMock);
        manager.addSubscription(FEED_1_URL);
        manager.addSubscription(FEED_2_URL);

        Set<Item> items = manager.refresh();
        assertThat(items).hasSize(4);
        List<String> guids = items.stream().map(i -> i.getGuid().orElse(null)).toList();
        assertThat(guids).containsExactlyInAnyOrder("a1", "a2", "b1", "b2");
    }
}
