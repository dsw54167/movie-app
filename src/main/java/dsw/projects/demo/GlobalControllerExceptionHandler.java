package dsw.projects.demo;

import dsw.projects.demo.movies.MovieController;
import dsw.projects.demo.movies.MovieNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;


@Slf4j
@RestControllerAdvice(assignableTypes = {MovieController.class})
public class GlobalControllerExceptionHandler {

    @ExceptionHandler(MovieNotFoundException.class)
    public ResponseEntity<Void> handleMovieNotFound(MovieNotFoundException exception) {
        log.warn(exception.getMessage());
        return ResponseEntity
                .notFound()
                .build();
    }


}
