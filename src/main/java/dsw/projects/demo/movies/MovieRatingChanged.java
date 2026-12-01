package dsw.projects.demo.movies;

import java.io.Serializable;

public record MovieRatingChanged(Long movieId, Double rating) implements Serializable {
    @Override
    public String toString() {
        return "MovieRatingChanged{" +
                "movieId=" + movieId +
                ", rating=" + rating +
                '}';
    }
}
