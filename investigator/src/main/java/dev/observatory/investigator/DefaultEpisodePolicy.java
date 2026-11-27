package dev.observatory.investigator;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!portfolio")
class DefaultEpisodePolicy implements EpisodePolicy {
    private final EpisodeStore episodes;

    DefaultEpisodePolicy(EpisodeStore episodes) {
        this.episodes = episodes;
    }

    @Override
    public void handle(AlertEvent event) {
        var insertedId = episodes.insertEpisode(event);
        if (insertedId.isPresent()) {
            episodes.enqueueFirstInvestigation(insertedId.get());
        } else if (event.resolved()) {
            episodes.closeMatchingEpisode(event);
        }
    }
}
