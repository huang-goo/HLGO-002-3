/*
 * MIT License
 *
 * Copyright (c) 2022, Apptastic Software
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.apptasticsoftware.rssreader;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Manages a collection of subscribed Feed URLs and supports incremental refresh,
 * returning only new items that have appeared since the last refresh.
 */
public class FeedSubscriptionManager {
    private static final Logger LOGGER = Logger.getLogger("com.apptasticsoftware.rssreader");

    private final Set<String> subscriptions = ConcurrentHashMap.newKeySet();
    private final Set<String> seenItemKeys = ConcurrentHashMap.newKeySet();
    private final RssReader rssReader;

    /**
     * Constructs a FeedSubscriptionManager with a default RssReader.
     */
    public FeedSubscriptionManager() {
        this(new RssReader());
    }

    /**
     * Constructs a FeedSubscriptionManager with the specified RssReader.
     *
     * @param rssReader the RssReader instance to use for fetching feeds
     */
    public FeedSubscriptionManager(RssReader rssReader) {
        Objects.requireNonNull(rssReader, "RssReader must not be null");
        this.rssReader = rssReader;
    }

    /**
     * Adds a feed URL to the subscription list.
     *
     * @param url the feed URL to subscribe to
     * @return true if the URL was added, false if it was already subscribed
     */
    public boolean addSubscription(String url) {
        Objects.requireNonNull(url, "URL must not be null");
        return subscriptions.add(url);
    }

    /**
     * Removes a feed URL from the subscription list.
     *
     * @param url the feed URL to unsubscribe from
     * @return true if the URL was removed, false if it was not subscribed
     */
    public boolean removeSubscription(String url) {
        Objects.requireNonNull(url, "URL must not be null");
        return subscriptions.remove(url);
    }

    /**
     * Returns an unmodifiable view of the currently subscribed feed URLs.
     *
     * @return set of subscribed feed URLs
     */
    public Set<String> getSubscriptions() {
        return Collections.unmodifiableSet(subscriptions);
    }

    /**
     * Checks whether a given URL is currently subscribed.
     *
     * @param url the feed URL to check
     * @return true if the URL is subscribed, false otherwise
     */
    public boolean isSubscribed(String url) {
        Objects.requireNonNull(url, "URL must not be null");
        return subscriptions.contains(url);
    }

    /**
     * Clears the history of seen items. The next refresh() will treat all items as new.
     */
    public void clearSeenItems() {
        seenItemKeys.clear();
    }

    /**
     * Refreshes all subscribed feeds and returns items that are new since the last refresh.
     * On the first call, all items are considered new.
     *
     * @return set of new Item objects
     * @throws IOException if an I/O error occurs while fetching any feed
     */
    public Set<Item> refresh() throws IOException {
        Set<Item> newItems = new LinkedHashSet<>();

        for (String url : subscriptions) {
            try (Stream<Item> itemStream = rssReader.read(url)) {
                List<Item> items = itemStream.collect(Collectors.toList());
                for (Item item : items) {
                    String key = getItemKey(item);
                    if (key != null && seenItemKeys.add(key)) {
                        newItems.add(item);
                    }
                }
            } catch (IOException e) {
                if (LOGGER.isLoggable(Level.WARNING)) {
                    LOGGER.log(Level.WARNING,
                            () -> String.format("Failed to refresh feed %s. Message: %s", url, e.getMessage()));
                }
                throw e;
            } catch (Exception e) {
                if (LOGGER.isLoggable(Level.WARNING)) {
                    LOGGER.log(Level.WARNING,
                            () -> String.format("Failed to refresh feed %s. Message: %s", url, e.getMessage()));
                }
            }
        }

        return newItems;
    }

    /**
     * Derives a unique key for an item. Uses guid if present, otherwise falls back to link.
     *
     * @param item the feed item
     * @return unique key string, or null if neither guid nor link is available
     */
    static String getItemKey(Item item) {
        return item.getGuid()
                .or(() -> item.getLink())
                .orElse(null);
    }
}
