package com.cartati.issuer.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.dto.BlockCardRequest;
import com.cartati.issuer.dto.CardClosureResponse;
import com.cartati.issuer.dto.CardLimitsRequest;
import com.cartati.issuer.dto.CardResponse;
import com.cartati.issuer.dto.CloseCardRequest;
import com.cartati.issuer.dto.IssueCardRequest;
import com.cartati.issuer.dto.IssuePrepaidCardRequest;
import com.cartati.issuer.dto.IssueVirtualCardRequest;
import com.cartati.issuer.dto.IssuedCardResponse;
import com.cartati.issuer.dto.RevealedCardResponse;
import com.cartati.issuer.dto.TopupRequest;
import com.cartati.issuer.dto.TopupResponse;
import com.cartati.issuer.dto.WalletProvisioningRequest;
import com.cartati.issuer.dto.WalletTokenResponse;
import com.cartati.issuer.service.CardRevealService;
import com.cartati.issuer.service.CardService;
import com.cartati.issuer.service.CardWalletService;
import com.cartati.issuer.service.PrepaidService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/issuer")
@Tag(name = "Cartes")
public class CardController {

    private final CardService cardService;
    private final PrepaidService prepaidService;
    private final CardWalletService walletService;
    private final CardRevealService revealService;

    public CardController(CardService cardService, PrepaidService prepaidService, CardWalletService walletService,
                          CardRevealService revealService) {
        this.cardService = cardService;
        this.prepaidService = prepaidService;
        this.walletService = walletService;
        this.revealService = revealService;
    }

    @PostMapping("/cards")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT')")
    @Operation(summary = "Émettre une carte classique : seule réponse contenant le PAN complet et le CVV (no-store)")
    public ResponseEntity<IssuedCardResponse> issue(@Valid @RequestBody IssueCardRequest request) {
        return issued(cardService.issueClassic(request));
    }

    @PostMapping("/cards/prepaid")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT')")
    @Operation(summary = "Émettre une prépayée (compte PREPAID vide, plafond selon le KYC) : PAN et CVV une seule fois")
    public ResponseEntity<IssuedCardResponse> issuePrepaid(@Valid @RequestBody IssuePrepaidCardRequest request) {
        return issued(cardService.issuePrepaid(request));
    }

    @PostMapping("/cards/virtual")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Créer une carte virtuelle temporaire (usage unique ou durée, montant maximum, commerçant "
            + "unique facultatif) sur un compte courant : PAN et CVV une seule fois")
    public ResponseEntity<IssuedCardResponse> issueVirtual(@Valid @RequestBody IssueVirtualCardRequest request) {
        return issued(cardService.issueVirtual(request));
    }

    @PostMapping("/cards/{id}/topups")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Recharger une prépayée (espèces au guichet ou depuis un compte courant), idempotent sur "
            + "topupId (201, puis 200 + Idempotent-Replayed) ; 422 PLAFOND_KYC_DEPASSE")
    public ResponseEntity<TopupResponse> topUp(@PathVariable UUID id, @Valid @RequestBody TopupRequest request) {
        PrepaidService.Result result = prepaidService.topUp(id, request);
        if (result.replayed()) {
            return ResponseEntity.status(HttpStatus.OK).header(AccountController.IDEMPOTENT_REPLAYED, "true")
                    .body(result.response());
        }
        return ResponseEntity.created(URI.create("/api/issuer/accounts/" + result.response().accountId() + "/ledger"))
                .body(result.response());
    }

    @PostMapping("/cards/{id}/close")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Clôturer une prépayée (solde remboursé sur un compte courant) ou révoquer une virtuelle ; "
            + "idempotent ; 409 PROVISIONS_EN_COURS")
    public CardClosureResponse close(@PathVariable UUID id, @RequestBody(required = false) CloseCardRequest request) {
        return cardService.close(id, request);
    }

    private static ResponseEntity<IssuedCardResponse> issued(IssuedCardResponse issued) {
        return ResponseEntity.created(URI.create("/api/issuer/cards/" + issued.card().id()))
                .cacheControl(CacheControl.noStore())
                .body(issued);
    }

    @GetMapping("/cards/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Consulter une carte (PAN masqué)")
    public CardResponse findById(@PathVariable UUID id) {
        return cardService.findById(id);
    }

    @GetMapping("/accounts/{accountId}/cards")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Cartes d'un compte (PAN masqués)")
    public List<CardResponse> findByAccount(@PathVariable UUID accountId) {
        return cardService.findByAccount(accountId);
    }

    @PostMapping("/cards/{id}/block")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Bloquer (TEMPORARY) ou mettre en opposition (LOST, STOLEN) ; idempotent")
    public CardResponse block(@PathVariable UUID id, @Valid @RequestBody BlockCardRequest request) {
        return cardService.block(id, request.reason());
    }

    @PostMapping("/cards/{id}/unblock")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Lever un blocage temporaire (409 OPPOSITION_DEFINITIVE après perte ou vol)")
    public CardResponse unblock(@PathVariable UUID id) {
        return cardService.unblock(id);
    }

    @PutMapping("/cards/{id}/limits")
    @PreAuthorize("hasAnyRole('ADMIN', 'AGENT', 'CLIENT')")
    @Operation(summary = "Modifier les plafonds jour/mois (centimes), dans les maximums de la banque")
    public CardResponse changeLimits(@PathVariable UUID id, @Valid @RequestBody CardLimitsRequest request) {
        return cardService.changeLimits(id, request);
    }

    @PostMapping("/cards/{id}/wallet")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Ajouter sa carte active au portefeuille mobile (token du token-service) ; idempotent "
            + "par carte et appareil")
    public ResponseEntity<WalletTokenResponse> addToWallet(@PathVariable UUID id,
                                                           @Valid @RequestBody WalletProvisioningRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(walletService.addToWallet(id, request.deviceId()));
    }

    @PostMapping("/cards/{id}/reveal")
    @PreAuthorize("hasRole('CLIENT')")
    @Operation(summary = "Afficher le PAN complet de sa carte (jeton de moins de 120 s : mot de passe ressaisi)")
    public ResponseEntity<RevealedCardResponse> reveal(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(revealService.reveal(id));
    }
}
