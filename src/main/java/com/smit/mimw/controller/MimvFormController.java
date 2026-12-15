package com.smit.mimw.controller;

import com.smit.mimw.dto.ApiResponse;
import com.smit.mimw.dto.BrandsResponse;
import com.smit.mimw.dto.FormBuildRequest;
import com.smit.mimw.dto.FormBuildResponse;
import com.smit.mimw.dto.FormUpdateRequest;
import com.smit.mimw.dto.FormXmlResponse;
import com.smit.mimw.dto.FormDeleteRequest;
import com.smit.mimw.dto.IsSuccessResponse;
import com.smit.mimw.dto.PreviewExistingResponse;
import com.smit.mimw.dto.SettingsRequest;
import com.smit.mimw.dto.TaxOfficesResponse;
import com.smit.mimw.dto.TaxPayerTypeRequest;
import com.smit.mimw.dto.TaxPayerTypesResponse;
import com.smit.mimw.service.MimvFormService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for all MIMV form endpoints.
 * Required headers on every request: mandatorId, companyId.
 */
@RestController
@RequestMapping("/mimv") //$NON-NLS-1$
public class MimvFormController {

    private final MimvFormService mimvFormService;

    public MimvFormController(MimvFormService mimvFormService) {
        this.mimvFormService = mimvFormService;
    }

    /**
     * GET /mimv/taxpayer/types
     * Returns all MIMV taxpayer type codes and descriptions from AS400.
     */
    @GetMapping("/taxpayer/types") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<TaxPayerTypesResponse>> getTaxPayerTypes(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId) { //$NON-NLS-1$

        TaxPayerTypesResponse response = mimvFormService.getTaxPayerTypes(mandatorId, companyId);
        return ResponseEntity.ok(ApiResponse.ok(response, "Taxpayer types fetched successfully.")); //$NON-NLS-1$
    }

    /**
     * POST /mimv/taxpayer/type
     * Saves taxpayer type selection.
     */
    @PostMapping("/taxpayer/type") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<IsSuccessResponse>> saveTaxPayerType(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody List<TaxPayerTypeRequest> requests) {

        IsSuccessResponse response = mimvFormService.saveTaxPayerType(mandatorId, companyId, requests);
        return ResponseEntity.ok(ApiResponse.ok(response, "Taxpayer type saved successfully.")); //$NON-NLS-1$
    }

    /**
     * POST /mimv/settings
     * Saves the "Postavke" tab: taxpayer types, destination e-mail and customs office (MIMV_POSTAVKE).
     */
    @PostMapping("/settings") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<IsSuccessResponse>> saveSettings(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody SettingsRequest request) {

        IsSuccessResponse response = mimvFormService.saveSettings(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(response, "Settings saved successfully.")); //$NON-NLS-1$
    }

    /**
     * POST /mimv/form/build
     * Builds a MIMV form: inserts MIMV_DETALJ from AS400 HF tables,
     * computes totals, then inserts MIMV_ZAGLAVLJE. Returns the saved header.
     */
    @PostMapping("/form/build") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<FormBuildResponse>> buildForm(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormBuildRequest request) {

        FormBuildResponse response = mimvFormService.buildForm(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(response, "Form built successfully.")); //$NON-NLS-1$
    }

    /**
     * POST /mimv/form/build/update
     * Replaces an existing MIMV form in Pantheon MSSQL using caller-supplied data.
     * No AS400 reads are performed — all zaglavlje and detalji data comes from the request body.
     * The form is identified by the key fields inside request.data.zaglavlje
     * (oibObveznika, datumPP, sifraObrascaPP, redniBrojPP, redniBrojPPProm).
     */
    @PostMapping("/form/build/update") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<FormBuildResponse>> updateForm(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormUpdateRequest request)
    {
        FormBuildResponse response = mimvFormService.updateForm(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(response, "Form updated successfully.")); //$NON-NLS-1$
    }

    /**
     * GET /mimv/preview/existing
     * Returns all previously submitted MIMV forms from MIMV_ZAGLAVLJE.
     */
    @GetMapping("/preview/existing") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<PreviewExistingResponse>> getPreviewExisting(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId) { //$NON-NLS-1$

        PreviewExistingResponse response = mimvFormService.getPreviewExisting(mandatorId, companyId);
        return ResponseEntity.ok(ApiResponse.ok(response, "Existing forms fetched successfully.")); //$NON-NLS-1$
    }

    /**
     * GET /mimv/brands
     * Returns all vehicle brands from AS400.
     */
    @GetMapping("/brands") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<BrandsResponse>> getBrands(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId) { //$NON-NLS-1$

        BrandsResponse response = mimvFormService.getBrands(mandatorId, companyId);
        return ResponseEntity.ok(ApiResponse.ok(response, "Brands fetched successfully.")); //$NON-NLS-1$
    }

    /**
     * POST /mimv/form/confirm ("Preuzmi XML" in Ares)
     * Validates form data, builds the ET405AA XML document and returns it ({@code data.fileName},
     * {@code data.xml}); Ares saves it on the user's computer. The form is marked as sent.
     * Uses the same request body as POST /mimv/form/build/update.
     * Returns HTTP 400 with a Croatian description of all missing fields on validation failure.
     */
    @PostMapping("/form/confirm") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<FormXmlResponse>> confirmForm(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormUpdateRequest request)
    {
        FormXmlResponse xml = mimvFormService.confirmForm(mandatorId, companyId, request);
        return ResponseEntity.status(HttpStatus.OK)
                .body(ApiResponse.ok(xml, "XML obrasca " + xml.getFileName() + " je pripremljen.")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * POST /mimv/form/delete
     * Deletes a saved form that was never sent. Body: {"identificator": "..."}.
     * Returns 404 when the form does not exist and 400 when it was already sent.
     */
    @PostMapping("/form/delete") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<Void>> deleteForm(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormDeleteRequest request)
    {
        String identificator = mimvFormService.deleteForm(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(null, "Obrazac " + identificator + " je obrisan.")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * POST /mimv/form/unsend
     * Puts a sent form back in work (clears DATUM_SLANJA). Body: {"identificator": "..."}.
     * Returns 404 when the form does not exist and 400 when it was not sent.
     */
    @PostMapping("/form/unsend") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<Void>> unsendForm(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormDeleteRequest request)
    {
        String identificator = mimvFormService.unsendForm(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(null, "Obrazac " + identificator + " je vraćen u izradu.")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * POST /mimv/form/loaded
     * Marks a downloaded form (POSLANO) as loaded into customs (UCITAN, final). Body: {"identificator": "..."}.
     * Returns 404 when the form does not exist and 400 when its XML was not downloaded or it is already loaded.
     */
    @PostMapping("/form/loaded") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<Void>> markFormLoaded(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId, //$NON-NLS-1$
            @RequestBody FormDeleteRequest request)
    {
        String identificator = mimvFormService.markFormLoaded(mandatorId, companyId, request);
        return ResponseEntity.ok(ApiResponse.ok(null, "Obrazac " + identificator + " je označen kao učitan u Carinu.")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    /**
     * GET /mimv/tax/offices
     * Returns all customs/tax offices from AS400.
     */
    @GetMapping("/tax/offices") //$NON-NLS-1$
    public ResponseEntity<ApiResponse<TaxOfficesResponse>> getTaxOffices(
            @RequestHeader("mandatorId") String mandatorId, //$NON-NLS-1$
            @RequestHeader("companyId") String companyId) { //$NON-NLS-1$

        TaxOfficesResponse response = mimvFormService.getTaxOffices(mandatorId, companyId);
        return ResponseEntity.ok(ApiResponse.ok(response, "Tax offices fetched successfully.")); //$NON-NLS-1$
    }
}
