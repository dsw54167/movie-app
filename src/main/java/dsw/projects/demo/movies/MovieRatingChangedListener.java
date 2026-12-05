package dsw.projects.demo.movies;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class MovieRatingChangedListener {

    private final MovieRepository movieRepository;

    @RabbitListener(queues = "movie-rating-queue")
    @CacheEvict(cacheNames = "movies", allEntries = true)
    @Transactional
    public void receiveMessage(MovieRatingChanged event) {
        var movie = movieRepository.findById(event.movieId()).orElseThrow();
        movie.updateRating(event.rating());
        movieRepository.save(movie);
        log.info("Movie rating change {} saved", event);
    }
}
