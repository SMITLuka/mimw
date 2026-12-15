package com.smit.mimw.service;

import com.smit.mimw.dto.Brand;
import com.smit.mimw.dto.BrandsResponse;
import com.smit.mimw.dto.CompanyData;
import com.smit.mimw.dto.FormBuildRequest;
import com.smit.mimw.dto.FormBuildResponse;
import com.smit.mimw.dto.FormDeleteRequest;
import com.smit.mimw.dto.FormUpdateData;
import com.smit.mimw.dto.FormUpdateRequest;
import com.smit.mimw.dto.FormXmlResponse;
import com.smit.mimw.dto.ZaglavljeUpdateData;
import com.smit.mimw.dto.IsSuccessResponse;
import com.smit.mimw.dto.MimvDetaljItem;
import com.smit.mimw.dto.MimvProcessedItem;
import com.smit.mimw.dto.MimvZaglavljeItem;
import com.smit.mimw.dto.PreviewExistingResponse;
import com.smit.mimw.dto.SettingsRequest;
import com.smit.mimw.dto.TaxOffice;
import com.smit.mimw.dto.TaxOfficesResponse;
import com.smit.mimw.dto.TaxPayerType;
import com.smit.mimw.dto.TaxPayerTypeRequest;
import com.smit.mimw.dto.TaxPayerTypesResponse;
import com.smit.mimw.exception.ResourceNotFoundException;
import com.smit.mimw.repository.As400Repository;
import com.smit.mimw.util.MimvXmlBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Service for all MIMV form operations.
 * Orchestrates AS400 reads, Pantheon writes, and form lifecycle.
 */
@Service
public class MimvFormService {

    private static final Logger log = LoggerFactory.getLogger(MimvFormService.class);

    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd"); //$NON-NLS-1$


    private final As400Repository as400Repository;

    public MimvFormService(As400Repository as400Repository)
    {
        this.as400Repository = as400Repository;
    }

    // -------------------------------------------------------------------------
    // Taxpayer types
    // -------------------------------------------------------------------------

    /**
     * Returns all MIMV taxpayer types from MIMV_POSTAVKE.
     * Descriptions are fixed per type code; selected flag reflects the BIT value in the table.
     */
    public TaxPayerTypesResponse getTaxPayerTypes(String mandatorId, String companyId) {
        log.info("Fetching taxpayer types for mandatorId={}, companyId={}", mandatorId, companyId); //$NON-NLS-1$
        List<String> selectedCodes = as400Repository.fetchOdabraniTipoviObveznika();
        log.info("selectedCodes: {}", selectedCodes); //$NON-NLS-1$
        List<TaxPayerType> types = List.of(
                TaxPayerType.builder().taxPayerCode("MV01").taxPayerDescription("PROIZVOĐAČ MOTORNIH VOZILA").selected(selectedCodes.contains("MV01")).build(), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                TaxPayerType.builder().taxPayerCode("MV02").taxPayerDescription("TRGOVAC NOVIM MOT.VOZILIMA").selected(selectedCodes.contains("MV02")).build(), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                TaxPayerType.builder().taxPayerCode("MV03").taxPayerDescription("REG.TRGOVAC RABLJENIM MOT.VOZ.").selected(selectedCodes.contains("MV03")).build() //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        );
        As400Repository.Postavke postavke = as400Repository.fetchPostavke();
        return TaxPayerTypesResponse.builder()
                .taxPayerTypes(types)
                .destinationEmail(postavke.email())
                .taxOfficeCode(postavke.taxOfficeCode())
                .taxOfficeDescription(postavke.taxOfficeDescription())
                .build();
    }

    /**
     * Saves taxpayer type selection into MIMV_POSTAVKE (old endpoint, keeps e-mail and customs office).
     * The request list represents the selected codes; any code absent from the list is stored as 0.
     */
    public IsSuccessResponse saveTaxPayerType(String mandatorId, String companyId, List<TaxPayerTypeRequest> requests) {
        return saveSettings(mandatorId, companyId, SettingsRequest.builder().taxPayerTypes(requests).build(), false);
    }

    /**
     * Saves everything from the "Postavke" tab into MIMV_POSTAVKE: taxpayer types, e-mail and customs office.
     */
    public IsSuccessResponse saveSettings(String mandatorId, String companyId, SettingsRequest request) {
        return saveSettings(mandatorId, companyId, request, true);
    }

    private IsSuccessResponse saveSettings(String mandatorId, String companyId, SettingsRequest request, boolean withMailAndOffice) {
        List<TaxPayerTypeRequest> requests = request.getTaxPayerTypes() != null ? request.getTaxPayerTypes() : List.of();
        log.info("saveSettings for mandatorId={}, companyId={}, types={}", mandatorId, companyId, requests.size()); //$NON-NLS-1$
        for (TaxPayerTypeRequest r : requests) {
            if (r.getTaxPayerCode() == null || r.getTaxPayerCode().isBlank()) {
                throw new IllegalArgumentException("taxPayerCode is required."); //$NON-NLS-1$
            }
        }
        String email = null;
        String officeCode = null;
        String officeDesc = null;
        if (withMailAndOffice) {
            email      = request.getDestinationEmail() != null ? request.getDestinationEmail().trim() : ""; //$NON-NLS-1$
            officeCode = request.getTaxOfficeCode() != null ? request.getTaxOfficeCode().trim() : ""; //$NON-NLS-1$
            officeDesc = request.getTaxOfficeDescription() != null ? request.getTaxOfficeDescription().trim() : ""; //$NON-NLS-1$
            if (email.length() > 80) {
                throw new IllegalArgumentException("E-mail adresa smije imati najvise 80 znakova."); //$NON-NLS-1$
            }
            if (officeCode.length() > 6) {
                throw new IllegalArgumentException("Sifra carinskog ureda smije imati najvise 6 znakova."); //$NON-NLS-1$
            }
            if (officeDesc.length() > 50) {
                officeDesc = officeDesc.substring(0, 50);
            }
        }
        String oib = as400Repository.fetchOibFromPostavke();
        if (oib == null) {
            log.info("No existing row in MIMV_POSTAVKE, falling back to AS400 for OIB"); //$NON-NLS-1$
            oib = as400Repository.fetchOib();
        }
        if (oib == null || oib.isBlank()) {
            throw new IllegalArgumentException("OIB firme nije pronaden na AS400 (HDB, zapis BEN). " //$NON-NLS-1$
                    + "Provjerite AS400_DATA_GROUP u Integration Hubu."); //$NON-NLS-1$
        }
        boolean mv01 = requests.stream().anyMatch(r -> "MV01".equalsIgnoreCase(r.getTaxPayerCode()) && r.isSelected()); //$NON-NLS-1$
        boolean mv02 = requests.stream().anyMatch(r -> "MV02".equalsIgnoreCase(r.getTaxPayerCode()) && r.isSelected()); //$NON-NLS-1$
        boolean mv03 = requests.stream().anyMatch(r -> "MV03".equalsIgnoreCase(r.getTaxPayerCode()) && r.isSelected()); //$NON-NLS-1$
        as400Repository.upsertPostavke(oib, mv01, mv02, mv03, email, officeCode, officeDesc);
        return IsSuccessResponse.builder().isSuccess(true).build();
    }

    // -------------------------------------------------------------------------
    // Form build — POST /mimv/form/build
    // -------------------------------------------------------------------------

    /**
     * Builds a MIMV form:
     * <ol>
     *   <li>Fetch OIB from AS400 KB0D1.HDB</li>
     *   <li>Resolve SIFRA_OBRASCA_PP from taxPayerCode mapping</li>
     *   <li>Delete any existing MIMV_DETALJ rows for this key (idempotency)</li>
     *   <li>Insert MIMV_DETALJ from AS400 HF tables via linked server</li>
     *   <li>Compute UKUP_IZNOS totals from newly inserted MIMV_DETALJ rows</li>
     *   <li>Delete any existing MIMV_ZAGLAVLJE row for this key (idempotency)</li>
     *   <li>Insert MIMV_ZAGLAVLJE from request body + computed totals</li>
     * </ol>
     */
    public FormBuildResponse buildForm(String mandatorId, String companyId, FormBuildRequest request) {
        log.info("buildForm: mandatorId={}, companyId={}, taxPayerCode={}, dateFrom={}, dateTo={}, identificator={}", //$NON-NLS-1$
                mandatorId, companyId, request.getTaxPayerCode(), request.getDateFrom(), request.getDateTo(),
                request.getIdentificator());

        // 0. An existing form is opened by its identifier: exactly that saved form is returned, whatever
        //    format its identifier has. Nothing is built from AS400, so opening a form never creates a new one.
        if (request.getIdentificator() != null && !request.getIdentificator().isBlank()) {
            return loadSavedForm(request.getIdentificator().trim());
        }

        // 1. Resolve OIB, company data, and form type code
        String oib = as400Repository.fetchOib();
        log.info("Fetched company OIB from AS400 HDB: {}", oib != null ? "***" : "null"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

        CompanyData companyData = as400Repository.fetchCompanyData();
        log.info("Fetched company data from AS400 ZBEN1"); //$NON-NLS-1$

        String sifobr = toSifobr(request.getTaxPayerCode());
        log.info("Resolved sifobr='{}' from taxPayerCode='{}'", sifobr, request.getTaxPayerCode()); //$NON-NLS-1$

        int seqNum     = request.getSequentialNumberInPeriod() != null ? request.getSequentialNumberInPeriod() : 1;
        int versionNum = request.getVersionNumber() != null ? request.getVersionNumber() : 1;

        // The form is keyed by the first day of its period (as IVAS does), not by the day it was created,
        // so forms for different months built on the same day no longer overwrite each other.
        int formDateInt = request.getDateFrom() != null ? Integer.parseInt(request.getDateFrom().format(YYYYMMDD))
                : request.getFormDate() != null ? Integer.parseInt(request.getFormDate().format(YYYYMMDD)) : 0;
        String dateFrom = request.getDateFrom() != null ? request.getDateFrom().format(YYYYMMDD) : ""; //$NON-NLS-1$
        String dateTo   = request.getDateTo()   != null ? request.getDateTo().format(YYYYMMDD)   : ""; //$NON-NLS-1$

        // 2. Build the identifier as IVAS does: oib-ddMMyyyy(period start)-405-seq-version
        String compositeId = MimvXmlBuilder.identifier(oib, request.getDateFrom(), seqNum, versionNum);

        // 3. A form that is already saved is returned as saved: the user's changes (mileage, OIB, added or
        //    removed vehicles) must survive opening the form again. Only rebuild=true reads AS400 again.
        if (!Boolean.TRUE.equals(request.getRebuild())) {
            Optional<MimvZaglavljeItem> saved = as400Repository.fetchMimvZaglavlje(oib, formDateInt, sifobr, seqNum, versionNum);
            if (saved.isPresent()) {
                List<MimvDetaljItem> savedDetalji = as400Repository.fetchMimvDetalj(oib, formDateInt, sifobr, seqNum, versionNum);
                MimvZaglavljeItem savedZaglavlje = saved.get();
                savedZaglavlje.setSelectedTaxPayerTypes(as400Repository.fetchOdabraniTipoviObveznika(oib));
                log.info("Form {} already saved, returning it with {} vehicle(s) without reading AS400", //$NON-NLS-1$
                        savedZaglavlje.getId(), savedDetalji.size());
                return FormBuildResponse.builder()
                        .zaglavlje(savedZaglavlje)
                        .detalji(savedDetalji)
                        .build();
            }
        }

        // A form loaded into customs is final and is never rebuilt
        java.time.LocalDateTime loadedAt = as400Repository.fetchMimvLoadedAt(oib, formDateInt, sifobr, seqNum, versionNum);
        if (loadedAt != null)
        {
            throw new IllegalArgumentException(loadedMessage(compositeId, loadedAt, "ponovno napraviti")); //$NON-NLS-1$
        }

        // Remember when this version was created. A downloaded form (POSLANO) that is rebuilt is back in work,
        // because its downloaded XML no longer matches the data.
        java.time.LocalDateTime createdAt = as400Repository.fetchMimvCreatedAt(oib, formDateInt, sifobr, seqNum, versionNum);
        boolean existed = as400Repository.fetchMimvZaglavlje(oib, formDateInt, sifobr, seqNum, versionNum).isPresent();

        // 4. Delete existing detail rows first (FK child before parent)
        as400Repository.deleteMimvDetalj(oib, formDateInt, sifobr, seqNum, versionNum);

        // 4. Delete existing header row
        as400Repository.deleteMimvZaglavlje(oib, formDateInt, sifobr, seqNum, versionNum);

        // 5. Insert MIMV_ZAGLAVLJE with zero totals as placeholder — must exist before DETALJ due to FK_DETALJ_ZAGLAVLJE
        String actionCode = request.getActionCode() != null ? request.getActionCode() : "N"; //$NON-NLS-1$
        as400Repository.insertMimvZaglavlje(oib, formDateInt, sifobr, compositeId,
                request, companyData.getCompanyDescription(), companyData.getCompanySeat(),
                BigDecimal.ZERO, BigDecimal.ZERO);

        // 6. Insert MIMV_DETALJ from AS400 HF tables — FK satisfied by step 5
        as400Repository.insertMimvDetalj(mandatorId, oib, formDateInt, sifobr,
                seqNum, versionNum, dateFrom, dateTo);

        // 7. Compute totals from inserted detail rows and update header
        BigDecimal[] totals = as400Repository.sumMimvDetaljTotals(oib, formDateInt, sifobr, seqNum, versionNum);
        BigDecimal totalNew  = totals[0];
        BigDecimal totalUsed = totals[1];
        log.info("Computed totals: nova={}, rabljena={}", totalNew, totalUsed); //$NON-NLS-1$
        as400Repository.updateMimvZaglavljeTotals(oib, formDateInt, sifobr, seqNum, versionNum, totalNew, totalUsed);
        if (createdAt != null || !existed)
        {
            // A new form gets now; an older form that never had a creation time keeps none
            as400Repository.setMimvCreatedAt(oib, formDateInt, sifobr, seqNum, versionNum, createdAt);
        }

        // 8. Fetch the just-inserted detail rows and selected taxpa/**/yer types for the response
        List<MimvDetaljItem> detalji = as400Repository.fetchMimvDetalj(oib, formDateInt, sifobr, seqNum, versionNum);
        log.info("Fetched {} MIMV_DETALJ rows for response", detalji.size()); //$NON-NLS-1$

        List<String> selectedTypes = as400Repository.fetchOdabraniTipoviObveznika(oib);
        log.info("Fetched {} selected taxpayer types for oib=***", selectedTypes.size()); //$NON-NLS-1$

        MimvZaglavljeItem zaglavlje = MimvZaglavljeItem.builder()
                .id(compositeId)
                .oibObveznika(oib)
                .datumPP(formDateInt)
                .sifraObrascaPP(sifobr)
                .redniBrojPP(seqNum)
                .redniBrojPPProm(versionNum)
                .actionCode(actionCode)
                .dateFrom(request.getDateFrom())
                .dateTo(request.getDateTo())
                .taxOfficeCode(request.getTaxOfficeCode())
                .taxOfficeDescription(request.getTaxOfficeDescription())
                .companyDescription(companyData.getCompanyDescription())
                .companySeat(companyData.getCompanySeat())
                .destinationEmail(request.getDestinationEmail())
                .responsiblePerson(request.getResponsiblePerson())
                .taxPayerCode(request.getTaxPayerCode())
                .taxNewVehiclesSum(totalNew)
                .taxUsedVehiclesSum(totalUsed)
                .taxTotalSum(totalNew.add(totalUsed))
                .selectedTaxPayerTypes(selectedTypes)
                .build();

        return FormBuildResponse.builder()
                .zaglavlje(zaglavlje)
                .detalji(detalji)
                .build();
    }

    /**
     * Returns the saved form with this IDENTIFIKATOR exactly as it is stored.
     *
     * @throws ResourceNotFoundException when no form has this identifier
     */
    private FormBuildResponse loadSavedForm(String identificator) {
        As400Repository.SavedFormKey key = as400Repository.findMimvKeyByIdentifier(identificator)
                .orElseThrow(() -> new ResourceNotFoundException("Obrazac " + identificator //$NON-NLS-1$
                        + " ne postoji. Osvježite popis obrazaca.")); //$NON-NLS-1$

        MimvZaglavljeItem zaglavlje = as400Repository
                .fetchMimvZaglavlje(key.oib(), key.formDate(), key.sifobr(), key.seqNum(), key.versionNum())
                .orElseThrow(() -> new ResourceNotFoundException("Obrazac " + identificator + " ne postoji.")); //$NON-NLS-1$ //$NON-NLS-2$
        List<MimvDetaljItem> detalji = as400Repository
                .fetchMimvDetalj(key.oib(), key.formDate(), key.sifobr(), key.seqNum(), key.versionNum());
        zaglavlje.setSelectedTaxPayerTypes(as400Repository.fetchOdabraniTipoviObveznika());

        log.info("Opened saved form {} with {} vehicle(s)", identificator, detalji.size()); //$NON-NLS-1$
        return FormBuildResponse.builder()
                .zaglavlje(zaglavlje)
                .detalji(detalji)
                .build();
    }

    // -------------------------------------------------------------------------
    // Preview existing — GET /mimv/preview/existing
    // -------------------------------------------------------------------------

    /**
     * Returns all previously submitted MIMV forms from MIMV_ZAGLAVLJE.
     */
    public PreviewExistingResponse getPreviewExisting(String mandatorId, String companyId) {
        log.info("getPreviewExisting: mandatorId={}, companyId={}", mandatorId, companyId); //$NON-NLS-1$
        List<MimvProcessedItem> processed = as400Repository.fetchAllMimvZaglavlje();
        log.info("Fetched {} MIMV_ZAGLAVLJE rows", processed.size()); //$NON-NLS-1$
        return PreviewExistingResponse.builder()
                .mimvProcessed(processed)
                .build();
    }

    // -------------------------------------------------------------------------
    // Form update — POST /mimv/form/build/update
    // -------------------------------------------------------------------------

    /**
     * Updates an existing MIMV form in Pantheon MSSQL.
     * OIB is fetched from AS400 (read-only, same as /form/build). All other data comes from the request.
     * <ol>
     *   <li>Fetch OIB from AS400 KB0D1.HDB (transparent to caller)</li>
     *   <li>Resolve SIFRA_OBRASCA_PP from taxPayerCode</li>
     *   <li>Delete existing MIMV_DETALJ rows (FK child before parent)</li>
     *   <li>Delete existing MIMV_ZAGLAVLJE row</li>
     *   <li>Re-insert MIMV_ZAGLAVLJE from request data (zero-total placeholder)</li>
     *   <li>Batch-insert MIMV_DETALJ from request detalji list</li>
     *   <li>Recompute totals and update MIMV_ZAGLAVLJE</li>
     * </ol>
     * Returns the same {@link FormBuildResponse} structure as POST /mimv/form/build.
     *
     * @param mandatorId mandator identifier from request header
     * @param companyId  company identifier from request header
     * @param request    update payload — form key + mutable zaglavlje fields + replacement detalji
     */
    public FormBuildResponse updateForm(String mandatorId, String companyId, FormUpdateRequest request)
    {
        FormUpdateData     d       = request.getData();
        ZaglavljeUpdateData z      = d.getZaglavlje();
        List<MimvDetaljItem> detalji = d.getDetalji();

        String oib        = as400Repository.fetchOib();
        String sifobr     = toSifobr(d.getTaxPayerCode());
        int    formDate   = z != null && z.getDateFrom() != null ? Integer.parseInt(z.getDateFrom().format(YYYYMMDD))
                          : d.getFormDate() != null ? d.getFormDate() : 0;
        int    seqNum     = d.getSequentialNumberInPeriod()    != null ? d.getSequentialNumberInPeriod()    : 1;
        int    versionNum = d.getVersionNumber()               != null ? d.getVersionNumber()               : 1;

        log.info("updateForm: formDate={}, taxPayerCode={}, sifobr={}, seq={}, ver={}", //$NON-NLS-1$
                formDate, d.getTaxPayerCode(), sifobr, seqNum, versionNum);

        String compositeId = MimvXmlBuilder.identifier(oib, z != null ? z.getDateFrom() : null, seqNum, versionNum);

        // The opened form is overwritten in place under its own key, also when its identifier is in an older
        // format (another DATUM_PP / SIFRA_OBRASCA_PP). A new version ("Kopiraj") has another version number
        // and is saved under the computed key, so the original is never overwritten.
        As400Repository.SavedFormKey opened = as400Repository.findMimvKeyByIdentifier(d.getIdentificator()).orElse(null);
        if (opened != null && opened.seqNum() == seqNum && opened.versionNum() == versionNum) {
            oib         = opened.oib();
            formDate    = opened.formDate();
            sifobr      = opened.sifobr();
            compositeId = d.getIdentificator().trim();
            log.info("updateForm: overwriting opened form {}", compositeId); //$NON-NLS-1$
        }

        // A form can be changed until it is marked as loaded into customs (UCITAN); then it is corrected with a
        // new version ("Kopiraj"). Saving a form whose XML was already downloaded (POSLANO) makes it NOVI / ISPRAVAK
        // again: the header row is written anew without DATUM_SLANJA, because the downloaded XML is outdated.
        java.time.LocalDateTime loadedAt = as400Repository.fetchMimvLoadedAt(oib, formDate, sifobr, seqNum, versionNum);
        if (loadedAt != null)
        {
            throw new IllegalArgumentException(loadedMessage(compositeId, loadedAt, "mijenjati")); //$NON-NLS-1$
        }
        if (as400Repository.fetchMimvSentAt(oib, formDate, sifobr, seqNum, versionNum) != null)
        {
            log.info("updateForm: {} was downloaded before, it is back in work until its XML is downloaded again", compositeId); //$NON-NLS-1$
        }
        // Saving keeps the creation time; a new version ("Kopiraj") has none yet and gets now
        java.time.LocalDateTime createdAt = as400Repository.fetchMimvCreatedAt(oib, formDate, sifobr, seqNum, versionNum);
        boolean existed = as400Repository.fetchMimvZaglavlje(oib, formDate, sifobr, seqNum, versionNum).isPresent();

        // Delete child rows first (FK constraint), then parent
        as400Repository.deleteMimvDetalj(oib, formDate, sifobr, seqNum, versionNum);
        as400Repository.deleteMimvZaglavlje(oib, formDate, sifobr, seqNum, versionNum);

        // Insert ZAGLAVLJE placeholder — must exist before DETALJ due to FK_DETALJ_ZAGLAVLJE
        as400Repository.insertMimvZaglavljeFromZaglavlje(oib, formDate, sifobr, seqNum, versionNum,
                compositeId, d.getTaxPayerCode(), z, BigDecimal.ZERO, BigDecimal.ZERO);

        // Insert DETALJ from request body
        as400Repository.insertMimvDetaljFromItems(detalji, oib, formDate, sifobr, seqNum, versionNum);

        // Recompute totals and update ZAGLAVLJE
        BigDecimal[] totals  = as400Repository.sumMimvDetaljTotals(oib, formDate, sifobr, seqNum, versionNum);
        BigDecimal totalNew  = totals[0];
        BigDecimal totalUsed = totals[1];
        log.info("updateForm totals: nova={}, rabljena={}", totalNew, totalUsed); //$NON-NLS-1$
        as400Repository.updateMimvZaglavljeTotals(oib, formDate, sifobr, seqNum, versionNum, totalNew, totalUsed);
        if (createdAt != null || !existed)
        {
            // A new version gets now; an older form that never had a creation time keeps none
            as400Repository.setMimvCreatedAt(oib, formDate, sifobr, seqNum, versionNum, createdAt);
        }

        // Fetch persisted rows for response
        List<MimvDetaljItem> savedDetalji  = as400Repository.fetchMimvDetalj(oib, formDate, sifobr, seqNum, versionNum);
        List<String>         selectedTypes = as400Repository.fetchOdabraniTipoviObveznika(oib);

        MimvZaglavljeItem zaglavljeResponse = MimvZaglavljeItem.builder()
                .id(compositeId)
                .oibObveznika(oib)
                .datumPP(formDate)
                .sifraObrascaPP(sifobr)
                .redniBrojPP(seqNum)
                .redniBrojPPProm(versionNum)
                .actionCode(z.getActionCode() != null ? z.getActionCode() : "N") //$NON-NLS-1$
                .dateFrom(z.getDateFrom())
                .dateTo(z.getDateTo())
                .taxOfficeCode(z.getTaxOfficeCode())
                .taxOfficeDescription(z.getTaxOfficeDescription())
                .companyDescription(z.getCompanyDescription())
                .companySeat(z.getCompanySeat())
                .destinationEmail(z.getDestinationEmail())
                .responsiblePerson(z.getResponsiblePerson())
                .taxPayerCode(d.getTaxPayerCode())
                .taxNewVehiclesSum(totalNew)
                .taxUsedVehiclesSum(totalUsed)
                .taxTotalSum(totalNew.add(totalUsed))
                .selectedTaxPayerTypes(selectedTypes)
                .build();

        return FormBuildResponse.builder()
                .zaglavlje(zaglavljeResponse)
                .detalji(savedDetalji)
                .build();
    }

    // -------------------------------------------------------------------------
    // Brands
    // -------------------------------------------------------------------------

    /**
     * Returns all vehicle brands from AS400.
     */
    public BrandsResponse getBrands(String mandatorId, String companyId) {
        log.info("Fetching vehicle brands from AS400 for mandatorId={}", mandatorId); //$NON-NLS-1$
        List<Brand> brands = as400Repository.fetchBrands();
        return BrandsResponse.builder()
                .brands(brands)
                .build();
    }

    // -------------------------------------------------------------------------
    // Tax offices
    // -------------------------------------------------------------------------

    /**
     * Returns all customs/tax offices from AS400.
     */
    public TaxOfficesResponse getTaxOffices(String mandatorId, String companyId) {
        log.info("Fetching tax offices from AS400 for mandatorId={}", mandatorId); //$NON-NLS-1$
        List<TaxOffice> offices = as400Repository.fetchTaxOffices();
        return TaxOfficesResponse.builder()
                .taxOffices(offices)
                .build();
    }

    // -------------------------------------------------------------------------
    // Form confirm — POST /mimv/form/confirm
    // -------------------------------------------------------------------------

    /**
     * Validates the form data and generates the ET405AA XML document. The XML is returned to Ares,
     * which saves it on the user's computer ("Preuzmi XML"); it is no longer sent by e-mail.
     * The form is marked as sent (DATUM_SLANJA).
     * Throws {@link IllegalArgumentException} listing all missing fields when validation fails.
     *
     * @param mandatorId mandator identifier from request header
     * @param companyId  company identifier from request header
     * @param request    same payload as POST /mimv/form/build/update
     * @return file name and content of the XML
     */
    public FormXmlResponse confirmForm(String mandatorId, String companyId, FormUpdateRequest request)
    {
        FormUpdateData      data    = request.getData();
        ZaglavljeUpdateData z       = data != null ? data.getZaglavlje() : null;
        List<MimvDetaljItem> detalji = data != null ? data.getDetalji() : null;

        List<String> zaglavljeErrors = collectZaglavljeErrors(z, data);
        List<String> detaljiErrors   = collectDetaljiErrors(detalji);

        if (!zaglavljeErrors.isEmpty() || !detaljiErrors.isEmpty())
        {
            StringBuilder msg = new StringBuilder();
            if (!zaglavljeErrors.isEmpty())
            {
                msg.append("U zaglavlju nedostaje: ").append(String.join(", ", zaglavljeErrors)); //$NON-NLS-1$
            }
            if (!detaljiErrors.isEmpty())
            {
                if (msg.length() > 0)
                {
                    msg.append("; "); //$NON-NLS-1$
                }
                msg.append("U detaljima na nekim vozilima nedostaje: ").append(String.join(", ", detaljiErrors)); //$NON-NLS-1$
            }
            log.warn("confirmForm validation failed: {}", msg); //$NON-NLS-1$
            throw new IllegalArgumentException(msg.toString());
        }

        String oib = as400Repository.fetchOib();
        if (!isValidOib(oib))
        {
            String msg = "OIB obveznika procitan s AS400 (HDB, zapis BEN) nije ispravan: '" + (oib != null ? oib : "") //$NON-NLS-1$ //$NON-NLS-2$
                    + "'. Provjerite AS400_DATA_GROUP u Integration Hubu i OIB firme na AS400."; //$NON-NLS-1$
            log.warn("confirmForm: {}", msg); //$NON-NLS-1$
            throw new IllegalArgumentException(msg);
        }

        BigDecimal totalNew  = BigDecimal.ZERO;
        BigDecimal totalUsed = BigDecimal.ZERO;
        for (MimvDetaljItem item : detalji)
        {
            BigDecimal iznos = item.getObracunatiIznosPP() != null ? item.getObracunatiIznosPP() : BigDecimal.ZERO;
            if ("R".equalsIgnoreCase(item.getStatusVozila())) //$NON-NLS-1$
            {
                totalUsed = totalUsed.add(iznos);
            }
            else
            {
                totalNew = totalNew.add(iznos);
            }
        }
        log.info("confirmForm totals: nova={}, rabljena={}", totalNew, totalUsed); //$NON-NLS-1$

        String xmlContent = MimvXmlBuilder.build(oib, data, totalNew, totalUsed);

        int    seqNum   = data.getSequentialNumberInPeriod() != null ? data.getSequentialNumberInPeriod() : 1;
        int    verNum   = data.getVersionNumber()            != null ? data.getVersionNumber()            : 1;
        String filename = MimvXmlBuilder.fileName(oib, z.getDateFrom(), seqNum, verNum);
        log.info("confirmForm: XML {} generated for download", filename); //$NON-NLS-1$

        // Remember that the XML of this version was downloaded (status POSLANO). A form that is already loaded
        // into customs (UCITAN) can be downloaded again and stays UCITAN.
        As400Repository.SavedFormKey opened = as400Repository.findMimvKeyByIdentifier(data.getIdentificator()).orElse(null);
        if (opened != null && opened.seqNum() == seqNum && opened.versionNum() == verNum)
        {
            as400Repository.markMimvZaglavljeSent(opened.oib(), opened.formDate(), opened.sifobr(), seqNum, verNum);
        }
        else
        {
            int formDate = Integer.parseInt(z.getDateFrom().format(YYYYMMDD));
            as400Repository.markMimvZaglavljeSent(oib, formDate, toSifobr(data.getTaxPayerCode()), seqNum, verNum);
        }
        return FormXmlResponse.builder().fileName(filename).xml(xmlContent).build();
    }

    // -------------------------------------------------------------------------
    // Form delete — POST /mimv/form/delete
    // -------------------------------------------------------------------------

    /**
     * Deletes a saved form (header and all vehicles). Any form that is not loaded into customs can be deleted;
     * a loaded form (UCITAN) has to be corrected with a new version ("Kopiraj").
     *
     * @return the deleted identifier
     * @throws ResourceNotFoundException when no form has this identifier
     * @throws IllegalArgumentException  when the identifier is empty or the form is loaded into customs
     */
    public String deleteForm(String mandatorId, String companyId, FormDeleteRequest request)
    {
        String identificator = request != null && request.getIdentificator() != null ? request.getIdentificator().trim() : ""; //$NON-NLS-1$
        log.info("deleteForm: mandatorId={}, companyId={}, identificator={}", mandatorId, companyId, identificator); //$NON-NLS-1$
        if (identificator.isEmpty())
        {
            throw new IllegalArgumentException("Identifikator obrasca nije poslan."); //$NON-NLS-1$
        }

        List<As400Repository.SavedFormKey> forms = as400Repository.findMimvZaglavljeByIdentifier(identificator);
        if (forms.isEmpty())
        {
            throw new ResourceNotFoundException("Obrazac " + identificator + " ne postoji."); //$NON-NLS-1$ //$NON-NLS-2$
        }

        for (As400Repository.SavedFormKey f : forms)
        {
            if (f.loadedAt() != null)
            {
                throw new IllegalArgumentException(loadedMessage(identificator, f.loadedAt(), "obrisati")); //$NON-NLS-1$
            }
        }

        for (As400Repository.SavedFormKey f : forms)
        {
            as400Repository.deleteMimvDetalj(f.oib(), f.formDate(), f.sifobr(), f.seqNum(), f.versionNum());
            as400Repository.deleteMimvZaglavlje(f.oib(), f.formDate(), f.sifobr(), f.seqNum(), f.versionNum());
        }
        log.info("deleteForm: deleted {} form(s) with identificator={}", forms.size(), identificator); //$NON-NLS-1$
        return identificator;
    }

    // -------------------------------------------------------------------------
    // Form unsend — POST /mimv/form/unsend
    // -------------------------------------------------------------------------

    /**
     * Puts a sent form back in work by clearing DATUM_SLANJA ("Vrati u izradu"). Action and version are not
     * changed, so the form is NOVI (action N) or ISPRAVAK (action A) again and can be changed, saved, sent and
     * deleted. Meant for a form whose XML was e-mailed but not submitted to customs.
     *
     * @return the identifier
     * @throws ResourceNotFoundException when no form has this identifier
     * @throws IllegalArgumentException  when the identifier is empty or the form was not sent
     */
    public String unsendForm(String mandatorId, String companyId, FormDeleteRequest request)
    {
        String identificator = request != null && request.getIdentificator() != null ? request.getIdentificator().trim() : ""; //$NON-NLS-1$
        log.info("unsendForm: mandatorId={}, companyId={}, identificator={}", mandatorId, companyId, identificator); //$NON-NLS-1$
        if (identificator.isEmpty())
        {
            throw new IllegalArgumentException("Identifikator obrasca nije poslan."); //$NON-NLS-1$
        }

        List<As400Repository.SavedFormKey> forms = as400Repository.findMimvZaglavljeByIdentifier(identificator);
        if (forms.isEmpty())
        {
            throw new ResourceNotFoundException("Obrazac " + identificator + " ne postoji. Osvježite popis obrazaca."); //$NON-NLS-1$ //$NON-NLS-2$
        }
        for (As400Repository.SavedFormKey f : forms)
        {
            if (f.loadedAt() != null)
            {
                throw new IllegalArgumentException(loadedMessage(identificator, f.loadedAt(), "vratiti u izradu")); //$NON-NLS-1$
            }
        }
        if (forms.stream().allMatch(f -> f.sentAt() == null))
        {
            throw new IllegalArgumentException("Obrazac " + identificator + " nije poslan, pa ga ne treba vraćati u izradu."); //$NON-NLS-1$ //$NON-NLS-2$
        }

        for (As400Repository.SavedFormKey f : forms)
        {
            as400Repository.clearMimvSentAt(f.oib(), f.formDate(), f.sifobr(), f.seqNum(), f.versionNum());
        }
        log.info("unsendForm: {} is back in work", identificator); //$NON-NLS-1$
        return identificator;
    }

    // -------------------------------------------------------------------------
    // Form loaded into customs — POST /mimv/form/loaded
    // -------------------------------------------------------------------------

    /**
     * Marks a form whose XML was downloaded (POSLANO) as loaded into customs (UCITAN). UCITAN is final:
     * the form can no longer be changed, deleted or put back in work; it is corrected with a new version.
     *
     * @return the identifier
     * @throws ResourceNotFoundException when no form has this identifier
     * @throws IllegalArgumentException  when the identifier is empty, the XML was not downloaded or the form is
     *                                   already loaded
     */
    public String markFormLoaded(String mandatorId, String companyId, FormDeleteRequest request)
    {
        String identificator = request != null && request.getIdentificator() != null ? request.getIdentificator().trim() : ""; //$NON-NLS-1$
        log.info("markFormLoaded: mandatorId={}, companyId={}, identificator={}", mandatorId, companyId, identificator); //$NON-NLS-1$
        if (identificator.isEmpty())
        {
            throw new IllegalArgumentException("Identifikator obrasca nije poslan."); //$NON-NLS-1$
        }

        List<As400Repository.SavedFormKey> forms = as400Repository.findMimvZaglavljeByIdentifier(identificator);
        if (forms.isEmpty())
        {
            throw new ResourceNotFoundException("Obrazac " + identificator + " ne postoji. Osvježite popis obrazaca."); //$NON-NLS-1$ //$NON-NLS-2$
        }
        for (As400Repository.SavedFormKey f : forms)
        {
            if (f.loadedAt() != null)
            {
                throw new IllegalArgumentException("Obrazac " + identificator + " je već označen kao učitan " //$NON-NLS-1$ //$NON-NLS-2$
                        + f.loadedAt().format(DateTimeFormatter.ofPattern("d.M.yyyy. HH:mm")) + "."); //$NON-NLS-1$ //$NON-NLS-2$
            }
            if (f.sentAt() == null)
            {
                throw new IllegalArgumentException("Obrazac " + identificator + " još nije preuzet. Prvo preuzmite XML" //$NON-NLS-1$ //$NON-NLS-2$
                        + " (\"Preuzmi XML\"), učitajte ga u Carinu, pa ga označite kao učitan."); //$NON-NLS-1$
            }
        }

        for (As400Repository.SavedFormKey f : forms)
        {
            as400Repository.markMimvZaglavljeLoaded(f.oib(), f.formDate(), f.sifobr(), f.seqNum(), f.versionNum());
        }
        log.info("markFormLoaded: {} is loaded into customs (final)", identificator); //$NON-NLS-1$
        return identificator;
    }

    /** Message for an action that is refused because the form is loaded into customs (UCITAN). */
    private static String loadedMessage(String identificator, java.time.LocalDateTime loadedAt, String action)
    {
        return "Obrazac " + identificator + " je učitan u Carinu " //$NON-NLS-1$ //$NON-NLS-2$
                + loadedAt.format(DateTimeFormatter.ofPattern("d.M.yyyy. HH:mm")) //$NON-NLS-1$
                + " i ne može se " + action + ". Ispravak napravite novom verzijom (Kopiraj)."; //$NON-NLS-1$ //$NON-NLS-2$
    }

    private List<String> collectZaglavljeErrors(ZaglavljeUpdateData z, FormUpdateData data)
    {
        List<String> errors = new ArrayList<>();
        if (isBlank(z != null ? z.getTaxOfficeCode()       : null)) errors.add("šifra carinskog ureda"); //$NON-NLS-1$
        if (isBlank(z != null ? z.getTaxOfficeDescription(): null)) errors.add("opis carinskog ureda"); //$NON-NLS-1$
        if (isBlank(z != null ? z.getCompanyDescription()  : null)) errors.add("naziv obveznika"); //$NON-NLS-1$
        if (isBlank(z != null ? z.getCompanySeat()         : null)) errors.add("sjedište obveznika"); //$NON-NLS-1$
        if (isBlank(data != null ? data.getTaxPayerCode()  : null)) errors.add("vrsta obveznika (taxPayerCode)"); //$NON-NLS-1$
        if (z == null || z.getDateFrom() == null)                    errors.add("datum od (dateFrom)"); //$NON-NLS-1$
        if (z == null || z.getDateTo()   == null)                    errors.add("datum do (dateTo)"); //$NON-NLS-1$
        return errors;
    }

    private List<String> collectDetaljiErrors(List<MimvDetaljItem> detalji)
    {
        if (detalji == null || detalji.isEmpty())
        {
            return List.of("lista vozila je prazna"); //$NON-NLS-1$
        }
        Set<String> missing = new LinkedHashSet<>();
        for (MimvDetaljItem item : detalji)
        {
            if (item.getObracunatiIznosPP()    == null)                          missing.add("obračunati iznos PP"); //$NON-NLS-1$
            if (item.getDatumIzdavanjaRacuna() == null || item.getDatumIzdavanjaRacuna() == 0) missing.add("datum izdavanja računa"); //$NON-NLS-1$
            if (isBlank(item.getBrojRacuna()))                                   missing.add("broj računa"); //$NON-NLS-1$
            if (isBlank(item.getOib()))                                          missing.add("OIB kupca"); //$NON-NLS-1$
            if (isBlank(item.getPorezniObveznik()))                              missing.add("porezni obveznik"); //$NON-NLS-1$
            if (item.getProdajnaCijena()        == null)                         missing.add("prodajna cijena"); //$NON-NLS-1$
            if (item.getProsjEmisijaCO2()       == null)                         missing.add("prosječna emisija CO2"); //$NON-NLS-1$
            if (isBlank(item.getVinOznaka()))                                    missing.add("VIN oznaka"); //$NON-NLS-1$
            if (isBlank(item.getMarkaVozila()))                                  missing.add("marka vozila"); //$NON-NLS-1$
        }
        return new ArrayList<>(missing);
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * SIFRA_OBRASCA_PP. IVAS uses 405 (ET405AA) for every taxpayer type, so the code no longer
     * depends on MV02 / MV03.
     */
    private static String toSifobr(String taxPayerCode)
    {
        return MimvXmlBuilder.FORM_CODE;
    }

    /** Croatian OIB: 11 digits with an ISO 7064 (MOD 11,10) check digit. */
    static boolean isValidOib(String oib)
    {
        if (oib == null)
        {
            return false;
        }
        String o = oib.trim();
        if (!o.matches("\\d{11}")) //$NON-NLS-1$
        {
            return false;
        }
        int a = 10;
        for (int i = 0; i < 10; i++)
        {
            a = (a + (o.charAt(i) - '0')) % 10;
            if (a == 0)
            {
                a = 10;
            }
            a = (a * 2) % 11;
        }
        int check = (11 - a) % 10;
        return check == o.charAt(10) - '0';
    }

    private static boolean isBlank(String s)
    {
        return s == null || s.isBlank();
    }
}
