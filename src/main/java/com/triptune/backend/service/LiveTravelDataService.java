package com.triptune.backend.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

/**
 * Integrates live external travel APIs (Nominatim geocoding, OSRM / OpenRouteService routing,
 * Frankfurter FX rates, Amadeus Flights & Hotels, and Google Places) with caching and graceful
 * fallback when optional API keys are blank or unreachable.
 */
@Service
@Slf4j
public class LiveTravelDataService {

    @Getter
    @AllArgsConstructor
    public static class GeoPoint {
        private final double latitude;
        private final double longitude;
    }

    @Getter
    @AllArgsConstructor
    public static class RouteInfo {
        private final double distanceKm;
        private final double durationHours;
        private final boolean roadReachable;
        private final String source;
    }

    @Getter
    @AllArgsConstructor
    public static class PlaceInsight {
        private final Double rating;
        private final Integer priceLevel;
    }

    private final boolean enabled;
    private final String nominatimUrl;
    private final String osrmUrl;
    private final String frankfurterUrl;
    private final String openRouteServiceUrl;
    private final String openRouteServiceApiKey;
    private final String amadeusBaseUrl;
    private final String amadeusClientId;
    private final String amadeusClientSecret;
    private final String googlePlacesApiKey;
    private final String serpApiUrl;
    private final String serpApiKey;
    private final RestTemplate restTemplate;

    private final Map<String, GeoPoint> geocodeCache = new ConcurrentHashMap<>();
    private final Map<String, RouteInfo> routeCache = new ConcurrentHashMap<>();
    private final Map<String, Double> fxCache = new ConcurrentHashMap<>();
    private final Map<String, String> iataCache = new ConcurrentHashMap<>();
    private final Map<String, Double> flightPriceCache = new ConcurrentHashMap<>();
    private final Map<String, Double> hotelRateCache = new ConcurrentHashMap<>();
    private final Map<String, PlaceInsight> googlePlacesCache = new ConcurrentHashMap<>();

    private static final Map<String, String> CITY_TO_IATA = Map.ofEntries(
            Map.entry("coimbatore", "CJB"),
            Map.entry("cbe", "CJB"),
            Map.entry("chennai", "MAA"),
            Map.entry("bangalore", "BLR"),
            Map.entry("bengaluru", "BLR"),
            Map.entry("kochi", "COK"),
            Map.entry("cochin", "COK"),
            Map.entry("alleppey", "COK"),
            Map.entry("munnar", "COK"),
            Map.entry("thiruvananthapuram", "TRV"),
            Map.entry("trivandrum", "TRV"),
            Map.entry("varkala", "TRV"),
            Map.entry("kovalam", "TRV"),
            Map.entry("madurai", "IXM"),
            Map.entry("trichy", "TRZ"),
            Map.entry("thanjavur", "TRZ"),
            Map.entry("ooty", "CJB"),
            Map.entry("hyderabad", "HYD"),
            Map.entry("mumbai", "BOM"),
            Map.entry("delhi", "DEL"),
            Map.entry("new delhi", "DEL"),
            Map.entry("kolkata", "CCU"),
            Map.entry("pune", "PNQ"),
            Map.entry("goa", "GOI"),
            Map.entry("jaipur", "JAI"),
            Map.entry("udaipur", "UDR"),
            Map.entry("jodhpur", "JDH"),
            Map.entry("jaisalmer", "JSA"),
            Map.entry("varanasi", "VNS"),
            Map.entry("amritsar", "ATQ"),
            Map.entry("srinagar", "SXR"),
            Map.entry("gulmarg", "SXR"),
            Map.entry("kashmir", "SXR"),
            Map.entry("pahalgam", "SXR"),
            Map.entry("ladakh", "IXL"),
            Map.entry("andaman", "IXZ"),
            Map.entry("andaman and nicobar", "IXZ"),
            Map.entry("neil island", "IXZ"),
            Map.entry("darjeeling", "IXB"),
            Map.entry("gangtok", "IXB"),
            Map.entry("kalimpong", "IXB"),
            Map.entry("shillong", "GAU"),
            Map.entry("guwahati", "GAU"),
            Map.entry("lakshadweep", "AGX"),
            Map.entry("manali", "KUU"),
            Map.entry("shimla", "SLV"),
            Map.entry("agra", "AGR"),
            Map.entry("visakhapatnam", "VTZ"),
            Map.entry("bhubaneswar", "BBI"),
            Map.entry("ahmedabad", "AMD"),
            Map.entry("new york", "JFK"),
            Map.entry("nyc", "JFK"),
            Map.entry("paris", "CDG"),
            Map.entry("tokyo", "HND"),
            Map.entry("miami", "MIA"),
            Map.entry("grand canyon", "LAS"),
            Map.entry("london", "LHR"),
            Map.entry("dubai", "DXB"),
            Map.entry("singapore", "SIN"),
            Map.entry("bangkok", "BKK")
    );

    private volatile String amadeusAccessToken;
    private volatile Instant amadeusTokenExpiry = Instant.EPOCH;

    public LiveTravelDataService(
            @Value("${app.travel-api.enabled:true}") boolean enabled,
            @Value("${app.travel-api.timeout-ms:3500}") int timeoutMs,
            @Value("${app.travel-api.nominatim-url:https://nominatim.openstreetmap.org}") String nominatimUrl,
            @Value("${app.travel-api.osrm-url:https://router.project-osrm.org}") String osrmUrl,
            @Value("${app.travel-api.frankfurter-url:https://api.frankfurter.dev/v1}") String frankfurterUrl,
            @Value("${app.travel-api.openrouteservice.url:https://api.openrouteservice.org}") String openRouteServiceUrl,
            @Value("${app.travel-api.openrouteservice.api-key:}") String openRouteServiceApiKey,
            @Value("${app.travel-api.amadeus.base-url:https://test.api.amadeus.com}") String amadeusBaseUrl,
            @Value("${app.travel-api.amadeus.client-id:}") String amadeusClientId,
            @Value("${app.travel-api.amadeus.client-secret:}") String amadeusClientSecret,
            @Value("${app.travel-api.google-places.api-key:}") String googlePlacesApiKey,
            @Value("${app.travel-api.serpapi.url:https://serpapi.com}") String serpApiUrl,
            @Value("${app.travel-api.serpapi.api-key:}") String serpApiKey) {
        this.enabled = enabled;
        this.nominatimUrl = trimTrailingSlash(nominatimUrl);
        this.osrmUrl = trimTrailingSlash(osrmUrl);
        this.frankfurterUrl = trimTrailingSlash(frankfurterUrl);
        this.openRouteServiceUrl = trimTrailingSlash(openRouteServiceUrl);
        this.openRouteServiceApiKey = safeTrim(openRouteServiceApiKey);
        this.amadeusBaseUrl = trimTrailingSlash(amadeusBaseUrl);
        this.amadeusClientId = safeTrim(amadeusClientId);
        this.amadeusClientSecret = safeTrim(amadeusClientSecret);
        this.googlePlacesApiKey = safeTrim(googlePlacesApiKey);
        this.serpApiUrl = trimTrailingSlash(serpApiUrl);
        this.serpApiKey = safeTrim(serpApiKey);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutMs);
        factory.setReadTimeout(timeoutMs);
        this.restTemplate = new RestTemplate(factory);
    }

    public boolean isAmadeusConfigured() {
        return enabled && !amadeusClientId.isEmpty() && !amadeusClientSecret.isEmpty();
    }

    public boolean isSerpApiConfigured() {
        return enabled && !serpApiKey.isEmpty();
    }

    public boolean isGooglePlacesConfigured() {
        return enabled && !googlePlacesApiKey.isEmpty();
    }

    /**
     * Fetches live nightly hotel rates in INR using SerpApi Google Hotels API.
     */
    public Double getSerpApiHotelDailyRateInr(String destCity, String country, LocalDate checkIn, LocalDate checkOut) {
        if (!isSerpApiConfigured() || destCity == null || destCity.isBlank()) {
            return null;
        }
        LocalDate inDate = checkIn != null && checkIn.isAfter(LocalDate.now())
                ? checkIn : LocalDate.now().plusDays(14);
        LocalDate outDate = checkOut != null && outDateIsValid(inDate, checkOut)
                ? checkOut : inDate.plusDays(1);

        String cacheKey = ("serp-hotel:" + destCity + ":" + inDate + ":" + outDate).toLowerCase();
        if (hotelRateCache.containsKey(cacheKey)) {
            return hotelRateCache.get(cacheKey);
        }

        try {
            String queryText = destCity.trim() + (country != null && !country.isBlank() ? " " + country.trim() : "") + " hotels";
            String url = serpApiUrl + "/search.json?engine=google_hotels"
                    + "&q=" + URLEncoder.encode(queryText, StandardCharsets.UTF_8)
                    + "&check_in_date=" + inDate
                    + "&check_out_date=" + outDate
                    + "&adults=1&currency=INR&gl=in&hl=en"
                    + "&api_key=" + URLEncoder.encode(serpApiKey, StandardCharsets.UTF_8);

            ResponseEntity<Map> resp = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = resp.getBody();
            if (body != null && body.get("properties") instanceof List<?> props && !props.isEmpty()) {
                double sum = 0.0;
                int count = 0;
                for (Object item : props) {
                    if (item instanceof Map<?, ?> prop && prop.get("rate_per_night") instanceof Map<?, ?> rateMap) {
                        Object extracted = rateMap.get("extracted_lowest");
                        if (extracted instanceof Number n && n.doubleValue() > 0) {
                            sum += n.doubleValue();
                            count++;
                            if (count >= 5) {
                                break;
                            }
                        }
                    }
                }
                if (count > 0) {
                    double avgRate = Math.round((sum / count) / 50.0) * 50.0;
                    hotelRateCache.put(cacheKey, avgRate);
                    return avgRate;
                }
            }
        } catch (Exception e) {
            log.debug("SerpApi Google Hotels lookup failed for {}: {}", destCity, e.getMessage());
        }
        return null;
    }

    /**
     * Fetches live round-trip flight price in INR using SerpApi Google Flights API.
     */
    public Double getSerpApiFlightPriceInr(String originCity, String destCity, LocalDate departureDate, LocalDate returnDate) {
        if (!isSerpApiConfigured() || originCity == null || destCity == null) {
            return null;
        }
        String originIata = lookupStaticIata(originCity);
        String destIata = lookupStaticIata(destCity);
        if (originIata == null || destIata == null || originIata.equals(destIata)) {
            return null;
        }

        LocalDate dep = departureDate != null && departureDate.isAfter(LocalDate.now())
                ? departureDate : LocalDate.now().plusDays(14);
        LocalDate ret = returnDate != null && returnDate.isAfter(dep)
                ? returnDate : dep.plusDays(3);

        String cacheKey = ("serp-flight:" + originIata + "->" + destIata + ":" + dep + ":" + ret).toLowerCase();
        if (flightPriceCache.containsKey(cacheKey)) {
            return flightPriceCache.get(cacheKey);
        }

        try {
            String url = serpApiUrl + "/search.json?engine=google_flights"
                    + "&departure_id=" + originIata
                    + "&arrival_id=" + destIata
                    + "&outbound_date=" + dep
                    + "&return_date=" + ret
                    + "&currency=INR&gl=in&hl=en"
                    + "&api_key=" + URLEncoder.encode(serpApiKey, StandardCharsets.UTF_8);

            ResponseEntity<Map> resp = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = resp.getBody();
            Double price = extractSerpFlightPrice(body, "best_flights");
            if (price == null) {
                price = extractSerpFlightPrice(body, "other_flights");
            }
            if (price != null && price > 0) {
                double rounded = Math.round(price / 50.0) * 50.0;
                flightPriceCache.put(cacheKey, rounded);
                return rounded;
            }
        } catch (Exception e) {
            log.debug("SerpApi Google Flights lookup failed ({} -> {}): {}", originIata, destIata, e.getMessage());
        }
        return null;
    }

    private Double extractSerpFlightPrice(Map<?, ?> body, String key) {
        if (body == null || !(body.get(key) instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> flight && flight.get("price") instanceof Number n && n.doubleValue() > 0) {
                return n.doubleValue();
            }
        }
        return null;
    }

    private String lookupStaticIata(String city) {
        if (city == null) return null;
        String normalized = city.trim().toLowerCase();
        if (CITY_TO_IATA.containsKey(normalized)) {
            return CITY_TO_IATA.get(normalized);
        }
        for (Map.Entry<String, String> entry : CITY_TO_IATA.entrySet()) {
            if (entry.getKey().length() > 3 && normalized.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    public GeoPoint geocodeCity(String cityName) {
        if (!enabled || cityName == null || cityName.trim().isEmpty()) {
            return null;
        }
        String key = cityName.trim().toLowerCase();
        if (geocodeCache.containsKey(key)) {
            return geocodeCache.get(key);
        }

        try {
            String encoded = URLEncoder.encode(cityName.trim(), StandardCharsets.UTF_8);
            String url = nominatimUrl + "/search?q=" + encoded + "&format=json&limit=1";
            HttpHeaders headers = new HttpHeaders();
            headers.set("User-Agent", "TripTune-Backend/1.0");
            ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), List.class);
            List<?> body = response.getBody();
            if (body != null && !body.isEmpty() && body.get(0) instanceof Map<?, ?> first) {
                double lat = Double.parseDouble(String.valueOf(first.get("lat")));
                double lon = Double.parseDouble(String.valueOf(first.get("lon")));
                GeoPoint point = new GeoPoint(lat, lon);
                geocodeCache.put(key, point);
                return point;
            }
        } catch (Exception e) {
            log.debug("Nominatim geocode failed for '{}': {}", cityName, e.getMessage());
        }
        return null;
    }

    /**
     * Fetches real road distance and driving duration via OpenRouteService (when API key is set)
     * or free OSRM routing. Returns null if the destination is unreachable by road or lookup fails.
     */
    public RouteInfo getDrivingRoute(double startLat, double startLon, double destLat, double destLon, double straightLineKm) {
        if (!enabled || straightLineKm > 3000.0) {
            return null;
        }
        String key = String.format("%.3f,%.3f->%.3f,%.3f", startLat, startLon, destLat, destLon);
        if (routeCache.containsKey(key)) {
            return routeCache.get(key);
        }

        RouteInfo route = !openRouteServiceApiKey.isEmpty()
                ? fetchOpenRouteService(startLat, startLon, destLat, destLon)
                : fetchOsrmRoute(startLat, startLon, destLat, destLon);

        if (route != null) {
            routeCache.put(key, route);
        }
        return route;
    }

    private RouteInfo fetchOpenRouteService(double startLat, double startLon, double destLat, double destLon) {
        try {
            String url = openRouteServiceUrl + "/v2/directions/driving-car?api_key="
                    + URLEncoder.encode(openRouteServiceApiKey, StandardCharsets.UTF_8)
                    + "&start=" + startLon + "," + startLat
                    + "&end=" + destLon + "," + destLat;
            ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = response.getBody();
            if (body != null && body.get("features") instanceof List<?> features && !features.isEmpty()) {
                Map<?, ?> feature = (Map<?, ?>) features.get(0);
                Map<?, ?> props = (Map<?, ?>) feature.get("properties");
                Map<?, ?> summary = (Map<?, ?>) props.get("summary");
                double distanceKm = ((Number) summary.get("distance")).doubleValue() / 1000.0;
                double durationHours = ((Number) summary.get("duration")).doubleValue() / 3600.0;
                return new RouteInfo(distanceKm, durationHours, true, "OpenRouteService");
            }
        } catch (Exception e) {
            log.debug("OpenRouteService routing failed, falling back to OSRM: {}", e.getMessage());
            return fetchOsrmRoute(startLat, startLon, destLat, destLon);
        }
        return null;
    }

    private RouteInfo fetchOsrmRoute(double startLat, double startLon, double destLat, double destLon) {
        try {
            String url = osrmUrl + "/route/v1/driving/"
                    + startLon + "," + startLat + ";" + destLon + "," + destLat
                    + "?overview=false";
            ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = response.getBody();
            if (body != null && "Ok".equalsIgnoreCase(String.valueOf(body.get("code")))
                    && body.get("routes") instanceof List<?> routes && !routes.isEmpty()) {
                Map<?, ?> route = (Map<?, ?>) routes.get(0);
                double distanceKm = ((Number) route.get("distance")).doubleValue() / 1000.0;
                double durationHours = ((Number) route.get("duration")).doubleValue() / 3600.0;
                return new RouteInfo(distanceKm, durationHours, true, "OSRM");
            }
        } catch (Exception e) {
            log.debug("OSRM route lookup unavailable ({}): {}", urlHint(osrmUrl), e.getMessage());
        }
        return null;
    }

    public double getCurrencyRateToInr(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank() || "INR".equalsIgnoreCase(currencyCode)) {
            return 1.0;
        }
        String code = currencyCode.trim().toUpperCase();
        if (!enabled) {
            return fallbackFxRate(code);
        }
        if (fxCache.containsKey(code)) {
            return fxCache.get(code);
        }

        try {
            String url = frankfurterUrl + "/latest?from=" + URLEncoder.encode(code, StandardCharsets.UTF_8) + "&to=INR";
            ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = response.getBody();
            if (body != null && body.get("rates") instanceof Map<?, ?> rates && rates.get("INR") instanceof Number inr) {
                double rate = inr.doubleValue();
                fxCache.put(code, rate);
                return rate;
            }
        } catch (Exception e) {
            log.debug("Frankfurter FX lookup failed for {}: {}", code, e.getMessage());
        }
        return fallbackFxRate(code);
    }

    /**
     * Queries Amadeus Flight Offers Search for live round-trip airfare per adult in INR.
     * Returns null when Amadeus credentials are not configured or no flight route is found.
     */
    public Double getAmadeusFlightPriceInr(
            String originCity,
            double originLat,
            double originLon,
            String destCity,
            double destLat,
            double destLon,
            LocalDate departureDate,
            LocalDate returnDate) {
        if (!isAmadeusConfigured()) {
            return null;
        }

        String cacheKey = (originCity + "->" + destCity + ":" + departureDate).toLowerCase();
        if (flightPriceCache.containsKey(cacheKey)) {
            return flightPriceCache.get(cacheKey);
        }

        try {
            String token = getAmadeusToken();
            if (token == null) return null;

            String originIata = resolveNearestIata(originCity, originLat, originLon, token);
            String destIata = resolveNearestIata(destCity, destLat, destLon, token);
            if (originIata == null || destIata == null || originIata.equals(destIata)) {
                return null;
            }

            LocalDate dep = departureDate != null && departureDate.isAfter(LocalDate.now())
                    ? departureDate : LocalDate.now().plusDays(14);
            LocalDate ret = returnDate != null && returnDate.isAfter(dep)
                    ? returnDate : dep.plusDays(3);

            String url = amadeusBaseUrl + "/v2/shopping/flight-offers?originLocationCode=" + originIata
                    + "&destinationLocationCode=" + destIata
                    + "&departureDate=" + dep
                    + "&returnDate=" + ret
                    + "&adults=1&max=1";

            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Map<?, ?> body = response.getBody();
            if (body != null && body.get("data") instanceof List<?> offers && !offers.isEmpty()) {
                Map<?, ?> first = (Map<?, ?>) offers.get(0);
                Map<?, ?> price = (Map<?, ?>) first.get("price");
                double total = Double.parseDouble(String.valueOf(price.get("total")));
                String currency = String.valueOf(price.get("currency"));
                double inr = total * getCurrencyRateToInr(currency);
                flightPriceCache.put(cacheKey, inr);
                return inr;
            }
        } catch (Exception e) {
            log.debug("Amadeus flight search failed ({} -> {}): {}", originCity, destCity, e.getMessage());
        }
        return null;
    }

    /**
     * Queries Amadeus Hotel List + Hotel Offers for live nightly hotel price in INR.
     * Returns null when Amadeus credentials are not configured or no offers exist.
     */
    public Double getAmadeusHotelDailyRateInr(
            String destCity,
            double lat,
            double lon,
            LocalDate checkIn,
            LocalDate checkOut) {
        if (!isAmadeusConfigured()) {
            return null;
        }

        String cacheKey = (destCity + ":" + checkIn).toLowerCase();
        if (hotelRateCache.containsKey(cacheKey)) {
            return hotelRateCache.get(cacheKey);
        }

        try {
            String token = getAmadeusToken();
            if (token == null) return null;

            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);

            String listUrl = amadeusBaseUrl + "/v1/reference-data/locations/hotels/by-geocode?latitude="
                    + lat + "&longitude=" + lon + "&radius=25&radiusUnit=KM";
            ResponseEntity<Map> listResp = restTemplate.exchange(listUrl, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Map<?, ?> listBody = listResp.getBody();
            if (listBody == null || !(listBody.get("data") instanceof List<?> hotels) || hotels.isEmpty()) {
                return null;
            }

            StringBuilder hotelIds = new StringBuilder();
            int limit = Math.min(5, hotels.size());
            for (int i = 0; i < limit; i++) {
                Map<?, ?> hotel = (Map<?, ?>) hotels.get(i);
                if (i > 0) hotelIds.append(",");
                hotelIds.append(hotel.get("hotelId"));
            }

            LocalDate inDate = checkIn != null && checkIn.isAfter(LocalDate.now())
                    ? checkIn : LocalDate.now().plusDays(14);
            LocalDate outDate = checkOut != null && outDateIsValid(inDate, checkOut)
                    ? checkOut : inDate.plusDays(2);
            long nights = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(inDate, outDate));

            String offersUrl = amadeusBaseUrl + "/v3/shopping/hotel-offers?hotelIds=" + hotelIds
                    + "&checkInDate=" + inDate + "&checkOutDate=" + outDate + "&adults=1";
            ResponseEntity<Map> offersResp = restTemplate.exchange(offersUrl, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Map<?, ?> offersBody = offersResp.getBody();
            if (offersBody != null && offersBody.get("data") instanceof List<?> data && !data.isEmpty()) {
                double sumNightlyInr = 0.0;
                int count = 0;
                for (Object item : data) {
                    if (item instanceof Map<?, ?> hotelOffer
                            && hotelOffer.get("offers") instanceof List<?> offers && !offers.isEmpty()) {
                        Map<?, ?> firstOffer = (Map<?, ?>) offers.get(0);
                        Map<?, ?> price = (Map<?, ?>) firstOffer.get("price");
                        double total = Double.parseDouble(String.valueOf(price.get("total")));
                        String currency = String.valueOf(price.get("currency"));
                        sumNightlyInr += (total * getCurrencyRateToInr(currency)) / nights;
                        count++;
                    }
                }
                if (count > 0) {
                    double avgNightlyInr = sumNightlyInr / count;
                    hotelRateCache.put(cacheKey, avgNightlyInr);
                    return avgNightlyInr;
                }
            }
        } catch (Exception e) {
            log.debug("Amadeus hotel search failed for {}: {}", destCity, e.getMessage());
        }
        return null;
    }

    public PlaceInsight getGooglePlaceInsights(String placeName, String country) {
        if (!isGooglePlacesConfigured() || placeName == null) {
            return null;
        }
        String key = (placeName + "," + (country != null ? country : "")).toLowerCase();
        if (googlePlacesCache.containsKey(key)) {
            return googlePlacesCache.get(key);
        }

        try {
            String query = URLEncoder.encode(placeName + " " + (country != null ? country : ""), StandardCharsets.UTF_8);
            String url = "https://maps.googleapis.com/maps/api/place/textsearch/json?query=" + query
                    + "&key=" + URLEncoder.encode(googlePlacesApiKey, StandardCharsets.UTF_8);
            ResponseEntity<Map> resp = restTemplate.getForEntity(url, Map.class);
            Map<?, ?> body = resp.getBody();
            if (body != null && body.get("results") instanceof List<?> results && !results.isEmpty()) {
                Map<?, ?> first = (Map<?, ?>) results.get(0);
                Double rating = first.get("rating") instanceof Number n ? n.doubleValue() : null;
                Integer priceLevel = first.get("price_level") instanceof Number n ? n.intValue() : null;
                PlaceInsight insight = new PlaceInsight(rating, priceLevel);
                googlePlacesCache.put(key, insight);
                return insight;
            }
        } catch (Exception e) {
            log.debug("Google Places lookup failed for {}: {}", placeName, e.getMessage());
        }
        return null;
    }

    private synchronized String getAmadeusToken() {
        if (amadeusAccessToken != null && Instant.now().isBefore(amadeusTokenExpiry.minusSeconds(30))) {
            return amadeusAccessToken;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", amadeusClientId);
            form.add("client_secret", amadeusClientSecret);

            ResponseEntity<Map> resp = restTemplate.postForEntity(
                    amadeusBaseUrl + "/v1/security/oauth2/token",
                    new HttpEntity<>(form, headers),
                    Map.class);
            Map<?, ?> body = resp.getBody();
            if (body != null && body.get("access_token") != null) {
                amadeusAccessToken = String.valueOf(body.get("access_token"));
                long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 1700L;
                amadeusTokenExpiry = Instant.now().plusSeconds(expiresIn);
                return amadeusAccessToken;
            }
        } catch (Exception e) {
            log.warn("Failed to authenticate with Amadeus API: {}", e.getMessage());
        }
        return null;
    }

    private String resolveNearestIata(String city, double lat, double lon, String token) {
        String key = (city != null ? city.toLowerCase() : "") + ":" + String.format("%.2f,%.2f", lat, lon);
        if (iataCache.containsKey(key)) {
            return iataCache.get(key);
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            String url = amadeusBaseUrl + "/v1/reference-data/locations/airports?latitude="
                    + lat + "&longitude=" + lon + "&radius=250&page%5Blimit%5D=1";
            ResponseEntity<Map> resp = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            Map<?, ?> body = resp.getBody();
            if (body != null && body.get("data") instanceof List<?> data && !data.isEmpty()) {
                Map<?, ?> first = (Map<?, ?>) data.get(0);
                String code = String.valueOf(first.get("iataCode"));
                iataCache.put(key, code);
                return code;
            }
        } catch (Exception e) {
            log.debug("Amadeus airport lookup failed for {}: {}", city, e.getMessage());
        }
        return null;
    }

    private boolean outDateIsValid(LocalDate inDate, LocalDate outDate) {
        return outDate.isAfter(inDate);
    }

    private double fallbackFxRate(String code) {
        switch (code) {
            case "USD":
                return 85.0;
            case "EUR":
                return 92.0;
            case "GBP":
                return 108.0;
            default:
                return 85.0;
        }
    }

    private String trimTrailingSlash(String val) {
        if (val == null) return "";
        return val.endsWith("/") ? val.substring(0, val.length() - 1) : val;
    }

    private String safeTrim(String val) {
        return val == null ? "" : val.trim();
    }

    private String urlHint(String url) {
        return url != null && url.length() > 30 ? url.substring(0, 30) : url;
    }
}
