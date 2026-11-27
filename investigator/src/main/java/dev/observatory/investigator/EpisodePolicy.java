package dev.observatory.investigator;

@FunctionalInterface
interface EpisodePolicy {
    void handle(AlertEvent event);
}
