package ma.cber.customercommandservice;

import org.axonframework.modelling.command.AggregateNotFoundException;
import org.axonframework.modelling.command.ConcurrencyException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class CommandErrors {
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handle(Exception error) {
        Throwable scan = error;
        while (scan != null) {
            if (scan instanceof org.axonframework.commandhandling.CommandExecutionException commandFailure
                    && commandFailure.getDetails().filter("CUSTOMER_NOT_FOUND"::equals).isPresent()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Client introuvable"));
            }
            scan = scan.getCause() == scan ? null : scan.getCause();
        }
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        String message = "La commande n'a pas pu être exécutée";
        if (cause instanceof AggregateNotFoundException || error instanceof AggregateNotFoundException) {
            status = HttpStatus.NOT_FOUND; message = "Client introuvable";
        } else if (cause instanceof IllegalArgumentException ||
                error instanceof org.springframework.http.converter.HttpMessageNotReadableException ||
                error instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException) {
            status = HttpStatus.BAD_REQUEST; message = "Données client ou identifiant invalides";
        } else if (cause instanceof ConcurrencyException) {
            status = HttpStatus.CONFLICT; message = "Modification concurrente : réessayer";
        } else if (error instanceof org.springframework.web.HttpRequestMethodNotSupportedException) {
            status = HttpStatus.METHOD_NOT_ALLOWED; message = "Méthode non prise en charge";
        }
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, message));
    }
}
