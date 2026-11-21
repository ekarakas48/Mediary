USE mediary_db;
-- Demo media; not the 250,000-row performance dataset.
INSERT INTO media (title,release_year,genre,summary,media_type)
VALUES ('Inception',2010,'Sci-Fi','Dream exploration','Movie');
SET @id_movie = LAST_INSERT_ID();
INSERT INTO movie (media_id,duration_minutes,director) VALUES (@id_movie,148,'Christopher Nolan');
INSERT INTO media (title,release_year,genre,summary,media_type)
VALUES ('Breaking Bad',2008,'Drama','Crime drama series','TV_Show');
SET @id_show = LAST_INSERT_ID();
INSERT INTO tv_show (media_id,season_count,episode_count) VALUES (@id_show,5,62);
INSERT INTO media (title,release_year,genre,summary,media_type)
VALUES ('Dune',1965,'Sci-Fi','Science fiction novel','Book');
SET @id_book = LAST_INSERT_ID();
INSERT INTO book (media_id,page_count,author,publisher) VALUES (@id_book,412,'Frank Herbert','Chilton Books');
