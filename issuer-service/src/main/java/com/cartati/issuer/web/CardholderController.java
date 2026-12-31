package com.cartati.issuer.web;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.dto.CardholderResponse;
import com.cartati.issuer.dto.CreateCardholderRequest;
import com.cartati.issuer.service.CardholderService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Contrôleur mince : rôle d'entrée (@PreAuthorize), validation du DTO, le reste dans le service. */
@RestController
@RequestMapping("/api/issuer/cardholders")
@Tag(name = "Porteurs")
public class CardholderController {

    private final CardholderService cardholderService;

    public CardholderController(CardholderService cardholderService) {
        this.cardholderService = cardholderService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT')")
    @Operation(summary = "Ouvrir la relation bancaire d'un utilisateur (porteur + compte courant vide)")
    public ResponseEntity<CardholderResponse> create(@Valid @RequestBody CreateCardholderRequest request) {
        CardholderResponse created = cardholderService.create(request);
        return ResponseEntity.created(URI.create("/api/issuer/cardholders/" + created.id())).body(created);
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Le porteur connecté et ses comptes")
    public CardholderResponse me() {
        return cardholderService.findMine();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT')")
    @Operation(summary = "Consulter un porteur et ses comptes")
    public CardholderResponse findById(@PathVariable UUID id) {
        return cardholderService.findById(id);
    }
}
