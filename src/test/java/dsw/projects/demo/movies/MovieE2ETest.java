package dsw.projects.demo.movies;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MovieE2ETest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:15.2");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.13-management")
            .withAdminUser("admin")
            .withAdminPassword("password")
            .withCopyFileToContainer(MountableFile.forHostPath("rabbit-definition.json"), "/etc/rabbitmq/definitions.json")
            .withEnv("RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS",
                    "-rabbitmq_management load_definitions \"/etc/rabbitmq/definitions.json\"");

    @LocalServerPort
    int port;

    @Autowired
    RabbitTemplate rabbitTemplate;

    RestClient http;

    @BeforeEach
    void setUp() {
        http = RestClient.create("http://localhost:" + port);
        while (rabbitTemplate.receive("movie-created-queue") != null) { }
    }

    @Test
    void createMovieThenFetchItById() {
        String title = uniqueTitle();

        ResponseEntity<MovieDto> created = createMovie(title);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        MovieDto body = created.getBody();
        assertThat(body).isNotNull();
        assertThat(body.id()).isNotNull();
        assertThat(body.title()).isEqualTo(title);
        assertThat(body.rating()).isNull();

        URI location = created.getHeaders().getLocation();
        assertThat(location).isNotNull();
        assertThat(location.getPath()).isEqualTo("/movies/" + body.id());

        MovieDto fetched = http.get().uri(location).retrieve().body(MovieDto.class);
        assertThat(fetched).isEqualTo(body);
    }

    @Test
    void createMoviePublishesMovieCreatedEvent() {
        MovieDto movie = createMovie(uniqueTitle()).getBody();

        Object event = rabbitTemplate.receiveAndConvert("movie-created-queue", 5_000);

        assertThat(event).isEqualTo(new MovieCreatedEvent(movie.id()));
    }

    @Test
    void listContainsCreatedMovies() {
        MovieDto first = createMovie(uniqueTitle()).getBody();
        MovieDto second = createMovie(uniqueTitle()).getBody();

        MoviePage page = http.get().uri("/movies?page=0&size=1000").retrieve().body(MoviePage.class);

        assertThat(page).isNotNull();
        assertThat(page.content()).contains(first, second);
    }

    @Test
    void ratingChangedEventUpdatesMovieRating() {
        MovieDto movie = createMovie(uniqueTitle()).getBody();

        rabbitTemplate.convertAndSend("movie-rating", "movie-rating-queue-rk", new MovieRatingChanged(movie.id(), 7.5));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            MovieDto fetched = http.get().uri("/movies/{id}", movie.id()).retrieve().body(MovieDto.class);
            assertThat(fetched.rating()).isEqualTo(7.5);
        });
    }

    @Test
    void createMovieWithBlankTitleIsRejected() {
        HttpStatusCode status = http.post().uri("/movies")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", " "))
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<MovieDto> createMovie(String title) {
        return http.post().uri("/movies")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", title))
                .retrieve()
                .toEntity(MovieDto.class);
    }

    private static String uniqueTitle() {
        return "Film " + UUID.randomUUID();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MoviePage(List<MovieDto> content) { }
}
