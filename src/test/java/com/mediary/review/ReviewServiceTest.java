package com.mediary.review;

import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mediary.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewServiceTest {
    private final ReviewRepository repository = mock(ReviewRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final ReviewService service = new ReviewService(repository, currentUser);

    @BeforeEach
    void setUp() {
        when(currentUser.getCurrentUserId()).thenReturn(7L);
        when(repository.lockMedia(3)).thenReturn(Optional.of("Book"));
    }

    @Test
    void locksMediaBeforeCreatingAndRecalculatesAfterInsert() {
        when(repository.insert(7, 3, "Plan_to_Read", null, null)).thenReturn(9L);
        service.create(new CreateReviewRequest(IntNode.valueOf(3), "Plan_to_Read", null, null));
        var order = inOrder(repository);
        order.verify(repository).lockMedia(3);
        order.verify(repository).insert(7, 3, "Plan_to_Read", null, null);
        order.verify(repository).refreshAggregates(3);
        order.verify(repository).findRecord(9);
    }

    @Test
    void rejectsIncompatibleStatusAndCoercedRatings() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ReviewException.class, () ->
                service.create(new CreateReviewRequest(IntNode.valueOf(3), "Plan_to_Watch", null, null))).status());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ReviewException.class, () ->
                service.create(new CreateReviewRequest(IntNode.valueOf(3), "Finished", TextNode.valueOf("8"), null))).status());
        verify(repository, never()).refreshAggregates(anyLong());
    }

    @Test
    void mapsDuplicateInsertToConflict() {
        when(repository.insert(7, 3, "Finished", 8, "Great")).thenThrow(DuplicateKeyException.class);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ReviewException.class, () -> service.create(
                new CreateReviewRequest(IntNode.valueOf(3), "Finished", IntNode.valueOf(8), "Great"))).status());
        verify(repository, never()).refreshAggregates(anyLong());
    }

    @Test
    void deniesCrossUserUpdateAndDeleteBeforeMutation() {
        when(repository.findIdentity(9, false)).thenReturn(Optional.of(new ReviewRepository.ReviewIdentity(3, 8)));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ReviewException.class, () ->
                service.update(9, new UpdateReviewRequest("Finished", null, null))).status());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ReviewException.class, () -> service.delete(9)).status());
        verify(repository, times(2)).findIdentity(9, false);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rollsBackUpdateWhenAggregateRefreshFails() throws Exception {
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_REPEATABLE_READ);

        var proxy = new ProxyFactory(service);
        proxy.addAdvice(new TransactionInterceptor(
                new DataSourceTransactionManager(dataSource), new AnnotationTransactionAttributeSource()));
        var transactionalService = (ReviewService) proxy.getProxy();

        var identity = new ReviewRepository.ReviewIdentity(3, 7);
        when(repository.findIdentity(9, false)).thenReturn(Optional.of(identity));
        when(repository.findIdentity(9, true)).thenReturn(Optional.of(identity));
        doThrow(new IllegalStateException("Aggregate update failed")).when(repository).refreshAggregates(3);

        assertThrows(IllegalStateException.class,
                () -> transactionalService.update(9, new UpdateReviewRequest("Finished", null, null)));

        var order = inOrder(connection, repository);
        order.verify(connection).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        order.verify(connection).setAutoCommit(false);
        order.verify(repository).lockMedia(3);
        order.verify(repository).findIdentity(9, true);
        order.verify(repository).update(9, 7, "Finished", null, null);
        order.verify(repository).refreshAggregates(3);
        order.verify(connection).rollback();
        verify(connection, never()).commit();
    }
}
