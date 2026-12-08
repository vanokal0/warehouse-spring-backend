package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.services.GuestAccessDeniedException;
import com.vanokal0.warehouse_backend.services.GuestAccessExpiredException;
import com.vanokal0.warehouse_backend.services.NoRouteException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

// Scoped to SpotPointer controllers so existing endpoints keep their current error behavior.
@RestControllerAdvice(assignableTypes = {StoragePlaceController.class,
        WarehouseRouteController.class, SpotTaskController.class, SpotTaskGuestController.class,
        FloorplanController.class})
public class SpotPointerExceptionHandler {

    @ExceptionHandler(GuestAccessDeniedException.class)
    public ProblemDetail handleGuestAccessDenied(GuestAccessDeniedException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
        problem.setTitle("Invalid guest access");
        return problem;
    }

    @ExceptionHandler(GuestAccessExpiredException.class)
    public ProblemDetail handleGuestAccessExpired(GuestAccessExpiredException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.GONE, e.getMessage());
        problem.setTitle("Guest access ended");
        problem.setProperty("taskNumber", e.getTaskNumber());
        problem.setProperty("taskStatus", e.getTaskStatus() == null ? null : e.getTaskStatus().name());
        return problem;
    }

    @ExceptionHandler(NoRouteException.class)
    public ProblemDetail handleNoRoute(NoRouteException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        problem.setTitle("No route");
        problem.setProperty("fromNodeCode", e.getFromNodeCode());
        problem.setProperty("toNodeCode", e.getToNodeCode());
        problem.setProperty("reason", e.getReason().name());
        if (e.getStoragePlaceCode() != null) {
            problem.setProperty("storagePlaceCode", e.getStoragePlaceCode());
        }
        return problem;
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound(NoSuchElementException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleConflict(IllegalStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The resource was changed by someone else. Reload and try again.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleIntegrityViolation(DataIntegrityViolationException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The change conflicts with existing data. Reload and try again.");
    }
}
