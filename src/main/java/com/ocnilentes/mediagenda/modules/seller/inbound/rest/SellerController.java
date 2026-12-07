package com.ocnilentes.mediagenda.modules.seller.inbound.rest;

import com.ocnilentes.mediagenda.modules.seller.application.SellerService;
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@PanelApi
@RestController
@RequestMapping("/api/v1/panel/sellers")
public class SellerController {

    private final SellerService service;

    public SellerController(SellerService service) {
        this.service = service;
    }

    @GetMapping
    public List<SellerResponse> list() {
        return service.list().stream().map(SellerResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SellerResponse create(@RequestBody SellerService.SellerCommand request) {
        return SellerResponse.from(service.create(request));
    }

    @PatchMapping("/{id}")
    public SellerResponse update(@PathVariable String id, @RequestBody SellerService.SellerCommand request) {
        return SellerResponse.from(service.update(id, request));
    }

    public record SellerResponse(String id, String name, String storageSlot, boolean active) {
        static SellerResponse from(Seller seller) {
            return new SellerResponse(seller.id(), seller.name(), seller.storageSlot(), seller.active());
        }
    }
}
