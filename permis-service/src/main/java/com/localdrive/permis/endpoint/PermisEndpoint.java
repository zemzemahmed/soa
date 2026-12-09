package com.localdrive.permis.endpoint;

import com.localdrive.permis.config.DemoDelay;
import com.localdrive.permis.entity.Suspension;
import com.localdrive.permis.exception.InvalidPermisRequestException;
import com.localdrive.permis.service.PermisService;
import com.localdrive.permis.ws.ObtenirStatutConducteur;
import com.localdrive.permis.ws.ObtenirStatutConducteurResponse;
import com.localdrive.permis.ws.SuspensionType;
import com.localdrive.permis.ws.VerifierPermis;
import com.localdrive.permis.ws.VerifierPermisResponse;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import java.time.LocalDate;

@Endpoint
public class PermisEndpoint {

    private static final String NAMESPACE_URI = "http://permis.localdrive.com/ws";

    private final PermisService permisService;
    private final DatatypeFactory datatypeFactory;
    private final DemoDelay demoDelay;

    public PermisEndpoint(PermisService permisService, DemoDelay demoDelay) throws DatatypeConfigurationException {
        this.permisService = permisService;
        this.datatypeFactory = DatatypeFactory.newInstance();
        this.demoDelay = demoDelay;
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "VerifierPermis")
    @ResponsePayload
    public VerifierPermisResponse verifierPermis(@RequestPayload VerifierPermis request) {
        demoDelay.apply();
        String numeroPermis = requireNumeroPermis(request.getNumeroPermis());
        LocalDate dateNaissance = requireDateNaissance(request.getDateNaissance());

        PermisService.VerificationResult result =
                permisService.verifierPermis(numeroPermis, dateNaissance);

        VerifierPermisResponse response = new VerifierPermisResponse();
        response.setValide(result.valide());
        response.setCategorie(result.categorie());
        response.setDateExpiration(toXmlDate(result.dateExpiration()));
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "ObtenirStatutConducteur")
    @ResponsePayload
    public ObtenirStatutConducteurResponse obtenirStatutConducteur(
            @RequestPayload ObtenirStatutConducteur request) {

        demoDelay.apply();
        String numeroPermis = requireNumeroPermis(request.getNumeroPermis());
        PermisService.StatutConducteur statut =
                permisService.obtenirStatutConducteur(numeroPermis);

        ObtenirStatutConducteurResponse response = new ObtenirStatutConducteurResponse();
        response.setPointsRestants(statut.pointsRestants());

        ObtenirStatutConducteurResponse.Suspensions suspensions =
                new ObtenirStatutConducteurResponse.Suspensions();
        for (Suspension s : statut.suspensions()) {
            SuspensionType st = new SuspensionType();
            st.setMotif(s.getMotif());
            st.setDateDebut(toXmlDate(s.getDateDebut()));
            st.setDateFin(s.getDateFin() != null ? toXmlDate(s.getDateFin()) : null);
            suspensions.getSuspension().add(st);
        }
        response.setSuspensions(suspensions);

        return response;
    }

    private String requireNumeroPermis(String numeroPermis) {
        if (numeroPermis == null || numeroPermis.isBlank()) {
            throw new InvalidPermisRequestException("numeroPermis obligatoire");
        }
        return numeroPermis;
    }

    private LocalDate requireDateNaissance(XMLGregorianCalendar cal) {
        if (cal == null) {
            throw new InvalidPermisRequestException("dateNaissance invalide : format attendu yyyy-MM-dd");
        }
        try {
            return LocalDate.of(cal.getYear(), cal.getMonth(), cal.getDay());
        } catch (RuntimeException e) {
            throw new InvalidPermisRequestException("dateNaissance invalide : format attendu yyyy-MM-dd");
        }
    }

    private XMLGregorianCalendar toXmlDate(LocalDate date) {
        return datatypeFactory.newXMLGregorianCalendarDate(
                date.getYear(), date.getMonthValue(), date.getDayOfMonth(),
                javax.xml.datatype.DatatypeConstants.FIELD_UNDEFINED);
    }
}
