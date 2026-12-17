package com.triptune.backend.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.triptune.backend.dto.recommendation.DestinationRecommendationResponse;
import com.triptune.backend.entity.Activity;
import com.triptune.backend.entity.Destination;
import com.triptune.backend.entity.Trip;
import com.triptune.backend.entity.User;
import com.triptune.backend.entity.UserTravelProfile;
import com.triptune.backend.entity.UserInteraction;
import com.triptune.backend.enums.Interest;
import com.triptune.backend.enums.Mood;
import com.triptune.backend.enums.TravellerType;
import com.triptune.backend.enums.TripStatus;
import com.triptune.backend.enums.TravelPace;
import com.triptune.backend.enums.BudgetFlexibility;
import com.triptune.backend.repository.DestinationRepository;
import com.triptune.backend.repository.TripRepository;
import com.triptune.backend.repository.UserRepository;
import com.triptune.backend.repository.UserTravelProfileRepository;
import com.triptune.backend.repository.UserInteractionRepository;

import weka.core.Attribute;
import weka.core.DenseInstance;
import weka.core.Instance;
import weka.core.Instances;
import weka.classifiers.trees.RandomForest;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class DestinationRecommendationService {

    private final TripRepository tripRepository;
    private final DestinationRepository destinationRepository;
    private final UserRepository userRepository;
    private final UserTravelProfileRepository profileRepository;
    private final UserInteractionRepository userInteractionRepository;
    private final LiveTravelDataService liveTravelDataService;

    // Resolve popular starting locations to coordinates
    private static class Coordinate {
        final double latitude;
        final double longitude;

        Coordinate(double latitude, double longitude) {
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    private static final Map<String, Coordinate> CITIES_COORDINATES = new HashMap<>();
    static {
        // North America & Europe
        CITIES_COORDINATES.put("new york", new Coordinate(40.7128, -74.0060));
        CITIES_COORDINATES.put("nyc", new Coordinate(40.7128, -74.0060));
        CITIES_COORDINATES.put("los angeles", new Coordinate(34.0522, -118.2437));
        CITIES_COORDINATES.put("la", new Coordinate(34.0522, -118.2437));
        CITIES_COORDINATES.put("chicago", new Coordinate(41.8781, -87.6298));
        CITIES_COORDINATES.put("san francisco", new Coordinate(37.7749, -122.4194));
        CITIES_COORDINATES.put("sf", new Coordinate(37.7749, -122.4194));
        CITIES_COORDINATES.put("miami", new Coordinate(25.7617, -80.1918));
        CITIES_COORDINATES.put("boston", new Coordinate(42.3601, -71.0589));
        CITIES_COORDINATES.put("seattle", new Coordinate(47.6062, -122.3321));
        CITIES_COORDINATES.put("denver", new Coordinate(39.7392, -104.9903));
        CITIES_COORDINATES.put("austin", new Coordinate(30.2672, -97.7431));
        CITIES_COORDINATES.put("toronto", new Coordinate(43.6532, -79.3832));
        CITIES_COORDINATES.put("london", new Coordinate(51.5074, -0.1278));
        CITIES_COORDINATES.put("paris", new Coordinate(48.8566, 2.3522));
        CITIES_COORDINATES.put("berlin", new Coordinate(52.5200, 13.4050));
        CITIES_COORDINATES.put("rome", new Coordinate(41.9028, 12.4964));
        CITIES_COORDINATES.put("amsterdam", new Coordinate(52.3676, 4.9041));
        CITIES_COORDINATES.put("barcelona", new Coordinate(41.3874, 2.1686));
        CITIES_COORDINATES.put("istanbul", new Coordinate(41.0082, 28.9784));

        // Middle East, Asia-Pacific & Africa
        CITIES_COORDINATES.put("dubai", new Coordinate(25.2048, 55.2708));
        CITIES_COORDINATES.put("singapore", new Coordinate(1.3521, 103.8198));
        CITIES_COORDINATES.put("bangkok", new Coordinate(13.7563, 100.5018));
        CITIES_COORDINATES.put("tokyo", new Coordinate(35.6762, 139.6503));
        CITIES_COORDINATES.put("seoul", new Coordinate(37.5665, 126.9780));
        CITIES_COORDINATES.put("sydney", new Coordinate(-33.8688, 151.2093));
        CITIES_COORDINATES.put("cairo", new Coordinate(30.0444, 31.2357));

        // India
        CITIES_COORDINATES.put("mumbai", new Coordinate(19.0760, 72.8777));
        CITIES_COORDINATES.put("delhi", new Coordinate(28.6139, 77.2090));
        CITIES_COORDINATES.put("new delhi", new Coordinate(28.6139, 77.2090));
        CITIES_COORDINATES.put("bangalore", new Coordinate(12.9716, 77.5946));
        CITIES_COORDINATES.put("bengaluru", new Coordinate(12.9716, 77.5946));
        CITIES_COORDINATES.put("chennai", new Coordinate(13.0827, 80.2707));
        CITIES_COORDINATES.put("coimbatore", new Coordinate(11.0168, 76.9558));
        CITIES_COORDINATES.put("cbe", new Coordinate(11.0168, 76.9558));
        CITIES_COORDINATES.put("kochi", new Coordinate(9.9312, 76.2673));
        CITIES_COORDINATES.put("cochin", new Coordinate(9.9312, 76.2673));
        CITIES_COORDINATES.put("madurai", new Coordinate(9.9252, 78.1198));
        CITIES_COORDINATES.put("trichy", new Coordinate(10.7905, 78.7047));
        CITIES_COORDINATES.put("salem", new Coordinate(11.6643, 78.1460));
        CITIES_COORDINATES.put("mysore", new Coordinate(12.2958, 76.6394));
        CITIES_COORDINATES.put("mysuru", new Coordinate(12.2958, 76.6394));
        CITIES_COORDINATES.put("thiruvananthapuram", new Coordinate(8.5241, 76.9366));
        CITIES_COORDINATES.put("trivandrum", new Coordinate(8.5241, 76.9366));
        CITIES_COORDINATES.put("hyderabad", new Coordinate(17.3850, 78.4867));
        CITIES_COORDINATES.put("pune", new Coordinate(18.5204, 73.8567));
        CITIES_COORDINATES.put("kolkata", new Coordinate(22.5726, 88.3639));
        CITIES_COORDINATES.put("ahmedabad", new Coordinate(23.0225, 72.5714));
        CITIES_COORDINATES.put("jaipur", new Coordinate(26.9124, 75.7873));
        CITIES_COORDINATES.put("goa", new Coordinate(15.2993, 74.1240));
        CITIES_COORDINATES.put("chandigarh", new Coordinate(30.7333, 76.7794));
        CITIES_COORDINATES.put("lucknow", new Coordinate(26.8467, 80.9462));
        CITIES_COORDINATES.put("varanasi", new Coordinate(25.3176, 82.9739));
        CITIES_COORDINATES.put("nagpur", new Coordinate(21.1458, 79.0882));
        CITIES_COORDINATES.put("surat", new Coordinate(21.1702, 72.8311));
        CITIES_COORDINATES.put("visakhapatnam", new Coordinate(17.6868, 83.2185));
        CITIES_COORDINATES.put("bhubaneswar", new Coordinate(20.2961, 85.8245));
        CITIES_COORDINATES.put("guwahati", new Coordinate(26.1445, 91.7362));
    }

    public DestinationRecommendationService(
            TripRepository tripRepository,
            DestinationRepository destinationRepository,
            UserRepository userRepository,
            UserTravelProfileRepository profileRepository,
            UserInteractionRepository userInteractionRepository,
            LiveTravelDataService liveTravelDataService) {
        this.tripRepository = tripRepository;
        this.destinationRepository = destinationRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.userInteractionRepository = userInteractionRepository;
        this.liveTravelDataService = liveTravelDataService;
    }

    private User getAuthenticatedUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Authenticated user not found"));
    }

    @Transactional
    public List<DestinationRecommendationResponse> recommendDestinationsForTrip(Long tripId) {
        User user = getAuthenticatedUser();
        Trip trip = tripRepository.findByIdAndCreatedById(tripId, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Trip not found or you do not have permission to access it"));

        UserTravelProfile profile = profileRepository.findByUserId(user.getId()).orElse(null);

        String normalizedStart = trip.getStartingLocation() != null
                ? trip.getStartingLocation().trim().toLowerCase()
                : "";

        List<Destination> activeDestinations = destinationRepository.findAll().stream()
                .filter(d -> d.getActive() != null && d.getActive())
                .filter(d -> normalizedStart.isEmpty() || d.getName() == null
                        || !d.getName().trim().equalsIgnoreCase(normalizedStart))
                .collect(Collectors.toList());

        // 1. Fetch historical/Kaggle logs from the database
        List<UserInteraction> logs = userInteractionRepository != null
                ? userInteractionRepository.findAll()
                : new ArrayList<>();
        if (logs.isEmpty()) {
            log.warn("No user interaction logs found for training! Falling back to baseline calculations.");
        }

        // 2. Train the Weka RandomForest Model using these logs
        RandomForest model = null;
        Instances datasetStructure = null;
        ArrayList<Attribute> attributes = null;
        ArrayList<String> classValues = null;

        if (!logs.isEmpty()) {
            try {
                // Setup features
                attributes = new ArrayList<>();
                attributes.add(new Attribute("moodMatchScore"));
                attributes.add(new Attribute("paceCompatibilityScore"));
                attributes.add(new Attribute("budgetMatchScore"));
                attributes.add(new Attribute("distanceScore"));
                attributes.add(new Attribute("groupScore"));
                attributes.add(new Attribute("ratingScore"));

                // Target classification label (0.0 or 1.0)
                classValues = new ArrayList<>();
                classValues.add("0.0");
                classValues.add("1.0");
                attributes.add(new Attribute("selected", classValues));

                // Create dataset instances
                datasetStructure = new Instances("TravelRecommendationRF", attributes, logs.size());
                datasetStructure.setClassIndex(6);

                for (UserInteraction logEntry : logs) {
                    DenseInstance inst = new DenseInstance(7);
                    inst.setValue(attributes.get(0), logEntry.getMoodMatchScore());
                    inst.setValue(attributes.get(1), logEntry.getPaceCompatibilityScore());
                    inst.setValue(attributes.get(2), logEntry.getBudgetMatchScore());
                    inst.setValue(attributes.get(3), logEntry.getDistanceScore());
                    inst.setValue(attributes.get(4), logEntry.getGroupScore());
                    inst.setValue(attributes.get(5), logEntry.getRatingScore());
                    inst.setValue(attributes.get(6), logEntry.getSelected() == 1.0 ? 1 : 0);
                    datasetStructure.add(inst);
                }

                // Train classifier
                model = new RandomForest();
                model.buildClassifier(datasetStructure);
                log.info("Successfully trained Weka RandomForest model on {} logs.", logs.size());

            } catch (Exception e) {
                log.error("Failed to train Weka RandomForest model: ", e);
                model = null; // Fallback
            }
        }

        List<DestinationRecommendationResponse> recommendations = new ArrayList<>();
        Map<Long, Destination> destinationById = new HashMap<>();

        for (Destination dest : activeDestinations) {
            destinationById.put(dest.getId(), dest);
            recommendations.add(calculateScore(trip, profile, dest, model, datasetStructure, attributes, null));
        }

        List<DestinationRecommendationResponse> shortlist = recommendations.stream()
                .sorted(Comparator.comparing(DestinationRecommendationResponse::getOverallScore)
                        .thenComparing(DestinationRecommendationResponse::getBudgetMatchScore)
                        .thenComparing(DestinationRecommendationResponse::getRatingScore)
                        .reversed())
                .limit(10)
                .collect(Collectors.toList());

        List<DestinationRecommendationResponse> enriched = new ArrayList<>();
        for (int i = 0; i < shortlist.size(); i++) {
            DestinationRecommendationResponse candidate = shortlist.get(i);
            Destination dest = destinationById.get(candidate.getDestinationId());
            if (dest != null && liveTravelDataService != null) {
                LiveEnrichment live = fetchLiveEnrichment(trip, dest, i < 5);
                if (live != null) {
                    enriched.add(calculateScore(trip, profile, dest, model, datasetStructure, attributes, live));
                    continue;
                }
            }
            enriched.add(candidate);
        }

        List<DestinationRecommendationResponse> topRecommendations = enriched.stream()
                .sorted(Comparator.comparing(DestinationRecommendationResponse::getOverallScore)
                        .thenComparing(DestinationRecommendationResponse::getBudgetMatchScore)
                        .thenComparing(DestinationRecommendationResponse::getRatingScore)
                        .reversed())
                .limit(5)
                .collect(Collectors.toList());

        trip.setStatus(TripStatus.DESTINATION_RECOMMENDED);
        tripRepository.save(trip);

        return topRecommendations;
    }

    private static class LiveEnrichment {
        Double liveRoadDistanceKm;
        Double liveDrivingHours;
        String routeSource;
        Double liveDailyCostInr;
        Double liveFlightCostInr;
        String priceSource;
        Double liveRating;
    }

    private LiveEnrichment fetchLiveEnrichment(Trip trip, Destination dest, boolean allowPaidQuotaApis) {
        Coordinate start = resolveStartingLocation(trip.getStartingLocation());
        boolean hasCoords = start != null && dest.getLatitude() != null && dest.getLongitude() != null;

        LiveEnrichment enrichment = new LiveEnrichment();
        boolean anyLive = false;

        double straightLineKm = 0.0;
        if (hasCoords) {
            straightLineKm = calculateHaversineDistanceKm(start.latitude, start.longitude, dest.getLatitude(), dest.getLongitude());
            LiveTravelDataService.RouteInfo route = liveTravelDataService.getDrivingRoute(
                    start.latitude, start.longitude, dest.getLatitude(), dest.getLongitude(), straightLineKm);
            if (route != null && route.isRoadReachable()) {
                enrichment.liveRoadDistanceKm = route.getDistanceKm();
                enrichment.liveDrivingHours = route.getDurationHours();
                enrichment.routeSource = route.getSource();
                anyLive = true;
            }
        }

        if (allowPaidQuotaApis && liveTravelDataService.isSerpApiConfigured()) {
            Double serpHotel = liveTravelDataService.getSerpApiHotelDailyRateInr(
                    dest.getName(), dest.getCountry(), trip.getStartDate(), trip.getEndDate());
            if (serpHotel != null && serpHotel > 0) {
                enrichment.liveDailyCostInr = serpHotel + 500.0;
                enrichment.priceSource = "Google Hotels/Flights (SerpApi)";
                anyLive = true;
            }
            if (hasCoords && (enrichment.liveRoadDistanceKm == null || straightLineKm > 500.0)) {
                Double serpFlight = liveTravelDataService.getSerpApiFlightPriceInr(
                        trip.getStartingLocation(), dest.getName(), trip.getStartDate(), trip.getEndDate());
                if (serpFlight != null && serpFlight > 0) {
                    enrichment.liveFlightCostInr = serpFlight;
                    enrichment.priceSource = "Google Hotels/Flights (SerpApi)";
                    anyLive = true;
                }
            }
        } else if (allowPaidQuotaApis && liveTravelDataService.isAmadeusConfigured() && dest.getLatitude() != null && dest.getLongitude() != null) {
            Double hotelRate = liveTravelDataService.getAmadeusHotelDailyRateInr(
                    dest.getName(), dest.getLatitude(), dest.getLongitude(), trip.getStartDate(), trip.getEndDate());
            if (hotelRate != null && hotelRate > 0) {
                enrichment.liveDailyCostInr = hotelRate + 500.0;
                enrichment.priceSource = "Amadeus";
                anyLive = true;
            }
            if (hasCoords && (enrichment.liveRoadDistanceKm == null || straightLineKm > 500.0)) {
                Double flightPrice = liveTravelDataService.getAmadeusFlightPriceInr(
                        trip.getStartingLocation(), start.latitude, start.longitude,
                        dest.getName(), dest.getLatitude(), dest.getLongitude(),
                        trip.getStartDate(), trip.getEndDate());
                if (flightPrice != null && flightPrice > 0) {
                    enrichment.liveFlightCostInr = flightPrice;
                    enrichment.priceSource = "Amadeus";
                    anyLive = true;
                }
            }
        }

        if (allowPaidQuotaApis && liveTravelDataService.isGooglePlacesConfigured()) {
            LiveTravelDataService.PlaceInsight insight = liveTravelDataService.getGooglePlaceInsights(dest.getName(), dest.getCountry());
            if (insight != null && insight.getRating() != null) {
                enrichment.liveRating = insight.getRating();
                anyLive = true;
            }
        }

        return anyLive ? enrichment : null;
    }

    private DestinationRecommendationResponse calculateScore(Trip trip, UserTravelProfile profile, Destination dest, RandomForest model, Instances datasetStructure, ArrayList<Attribute> attributes, LiveEnrichment live) {
        double moodScore = calculateMoodScore(trip, profile, dest);
        double interestScore = calculateInterestScore(trip, dest);
        double totalEstimatedCost = estimateTotalCostPerPerson(trip, dest, live);
        double budgetScore = calculateBudgetScore(trip, dest, totalEstimatedCost);
        double groupScore = calculateGroupCompatibilityScore(trip, dest);
        double ratingScore = (live != null && live.liveRating != null)
                ? (live.liveRating / 5.0) * 100.0
                : calculateRatingScore(dest);
        double distanceScore = calculateDistanceScore(trip, dest, live);
        double profileScore = calculateProfileScore(trip, profile);
        double paceScore = calculatePaceCompatibilityScore(trip, dest);

        double heuristicScore;
        if (resolveStartingLocation(trip.getStartingLocation()) != null) {
            heuristicScore = (0.20 * moodScore)
                    + (0.20 * interestScore)
                    + (0.20 * budgetScore)
                    + (0.20 * distanceScore)
                    + (0.08 * paceScore)
                    + (0.06 * ratingScore)
                    + (0.06 * groupScore);
        } else {
            heuristicScore = (0.22 * moodScore)
                    + (0.22 * interestScore)
                    + (0.20 * budgetScore)
                    + (0.12 * paceScore)
                    + (0.08 * distanceScore)
                    + (0.08 * ratingScore)
                    + (0.08 * groupScore);
        }

        double overallScore = heuristicScore;

        // 3. Blend Weka RandomForest probability with multi-factor preference score (including interests)
        if (model != null && datasetStructure != null && attributes != null) {
            try {
                DenseInstance queryInstance = new DenseInstance(7);
                queryInstance.setDataset(datasetStructure);
                queryInstance.setValue(attributes.get(0), moodScore);
                queryInstance.setValue(attributes.get(1), paceScore);
                queryInstance.setValue(attributes.get(2), budgetScore);
                queryInstance.setValue(attributes.get(3), distanceScore);
                queryInstance.setValue(attributes.get(4), groupScore);
                queryInstance.setValue(attributes.get(5), ratingScore);
                queryInstance.setMissing(6);

                double[] distribution = model.distributionForInstance(queryInstance);
                double mlScore = distribution[1] * 100.0;
                overallScore = Math.max(0.0, Math.min(100.0, (0.35 * mlScore) + (0.65 * heuristicScore)));
            } catch (Exception e) {
                log.warn("Error running RandomForest classifier inference, using fallback scoring: ", e);
            }
        }

        List<String> reasons = new ArrayList<>();
        List<String> risks = new ArrayList<>();

        // Generate descriptive reasons/risks
        if (budgetScore >= 80) {
            reasons.add("Fits well within your budget.");
        } else if (budgetScore < 50) {
            risks.add("Estimated daily expenses may exceed your budget.");
        }

        if (interestScore >= 65) {
            reasons.add("Strong match for your selected interests.");
        } else if (interestScore < 30) {
            risks.add("Limited activities matching your selected interests.");
        }

        if (moodScore >= 65) {
            reasons.add("Matches your desired mood indicators.");
        }
        
        if (paceScore >= 75) {
            reasons.add("Aligns perfectly with your preferred travel pace.");
        } else if (paceScore < 40) {
            risks.add("Pace of activities at this spot might not align with your schedule.");
        }

        if (ratingScore >= 80) {
            reasons.add("Highly rated by other travellers.");
        }

        if (distanceScore >= 80) {
            if (live != null && live.liveRoadDistanceKm != null) {
                reasons.add(String.format("Live road route (%s): %.0f km (~%.1f hrs drive).",
                        live.routeSource, live.liveRoadDistanceKm, live.liveDrivingHours));
            } else {
                reasons.add("Convenient travel distance from starting location.");
            }
        } else if (distanceScore < 40) {
            risks.add(trip.getMaximumTravelDistance() != null
                    ? "Exceeds your preferred maximum travel distance."
                    : "Long travel distance from your starting location.");
        }

        if (live != null && (live.liveDailyCostInr != null || live.liveFlightCostInr != null)) {
            reasons.add("Cost includes live " + (live.priceSource != null ? live.priceSource : "hotel/flight") + " pricing.");
        }

        if (groupScore >= 80) {
            reasons.add("Excellent safety and compatibility match for the group composition.");
        } else if (groupScore < 50) {
            risks.add("Might have limited suitable facilities/activities for children or elderly.");
        }

        BigDecimal estCostPerPerson = BigDecimal.valueOf(Math.round(totalEstimatedCost));

        return DestinationRecommendationResponse.builder()
                .destinationId(dest.getId())
                .destinationName(dest.getName())
                .state(dest.getState())
                .country(dest.getCountry())
                .description(dest.getDescription())
                .imageUrl(dest.getImageUrl())
                .moodMatchScore(moodScore)
                .groupCompatibilityScore(groupScore)
                .interestMatchScore(interestScore)
                .budgetMatchScore(budgetScore)
                .distanceConvenienceScore(distanceScore)
                .ratingScore(ratingScore)
                .profileCompatibilityScore(profileScore)
                .overallScore(overallScore)
                .estimatedCostPerPerson(estCostPerPerson)
                .recommendationReasons(reasons)
                .possibleRisks(risks)
                .build();
    }

    /**
     * Records positive and negative user interaction loops to grow the Random Forest training dataset.
     */
    @Transactional
    public void recordInteraction(Trip trip, Long selectedDestId) {
        try {
            UserTravelProfile profile = profileRepository.findByUserId(trip.getCreatedBy().getId()).orElse(null);
            
            // Fetch all active destinations as candidates
            List<Destination> activeDestinations = destinationRepository.findAll().stream()
                    .filter(d -> d.getActive() != null && d.getActive())
                    .collect(Collectors.toList());

            log.info("Logging trip choice interactions for User: {} and Trip: {}", trip.getCreatedBy().getId(), trip.getId());

            for (Destination dest : activeDestinations) {
                double moodScore = calculateMoodScore(trip, profile, dest);
                double estimatedCost = estimateTotalCostPerPerson(trip, dest, null);
                double budgetScore = calculateBudgetScore(trip, dest, estimatedCost);
                double groupScore = calculateGroupCompatibilityScore(trip, dest);
                double ratingScore = calculateRatingScore(dest);
                double distanceScore = calculateDistanceScore(trip, dest, null);
                double paceScore = calculatePaceCompatibilityScore(trip, dest);
                
                double selectedLabel = dest.getId().equals(selectedDestId) ? 1.0 : 0.0;
                
                // Record the selected one (Positive, selected = 1.0)
                // And sample some ignored candidates (Negative, selected = 0.0) to maintain balanced data ratio
                if (selectedLabel == 1.0 || (Math.random() < 0.25)) {
                    UserInteraction interaction = UserInteraction.builder()
                            .moodMatchScore(moodScore)
                            .paceCompatibilityScore(paceScore)
                            .budgetMatchScore(budgetScore)
                            .distanceScore(distanceScore)
                            .groupScore(groupScore)
                            .ratingScore(ratingScore)
                            .selected(selectedLabel)
                            .build();
                    userInteractionRepository.save(interaction);
                }
            }
            log.info("Logged interaction loop successfully.");
        } catch (Exception e) {
            log.error("Failed to log user trip interactions: ", e);
        }
    }

    // Per-mood keyword coverage across destination details and activities
    private double calculateMoodScore(Trip trip, UserTravelProfile profile, Destination dest) {
        Set<Mood> targetMoods = trip.getMoods();
        if (targetMoods == null || targetMoods.isEmpty()) {
            if (profile != null && profile.getPreferredMoods() != null) {
                targetMoods = profile.getPreferredMoods();
            }
        }
        if (targetMoods == null || targetMoods.isEmpty()) {
            return 50.0;
        }

        Set<String> destKeywords = extractDestinationTokens(dest);
        if (destKeywords.isEmpty()) {
            return 20.0;
        }

        double totalMoodScore = 0.0;
        for (Mood m : targetMoods) {
            Set<String> moodKeywords = getKeywordsForMood(m);
            long hits = moodKeywords.stream().filter(destKeywords::contains).count();
            double moodScore;
            if (hits == 0) {
                moodScore = 20.0;
            } else if (hits == 1) {
                moodScore = 55.0;
            } else if (hits == 2) {
                moodScore = 72.0;
            } else if (hits == 3) {
                moodScore = 86.0;
            } else {
                moodScore = Math.min(100.0, 90.0 + (hits - 3) * 3.0);
            }
            totalMoodScore += moodScore;
        }

        return totalMoodScore / targetMoods.size();
    }

    private Set<String> getKeywordsForMood(Mood mood) {
        Set<String> keywords = new HashSet<>();
        switch (mood) {
            case RELAXED:
                keywords.addAll(List.of("relax", "relaxed", "relaxing", "relaxation", "beach", "beaches", "calm", "resort", "resorts", "quiet", "spa", "scenic", "slow", "peaceful", "serene", "nature", "chill", "backwater", "backwaters", "houseboat", "island"));
                break;
            case ADVENTUROUS:
                keywords.addAll(List.of("adventure", "adventurous", "hike", "hiking", "climb", "climbing", "explore", "wild", "trek", "trekking", "treks", "sports", "active", "mountain", "mountains", "rafting", "outdoor", "wilderness", "energetic", "ski", "skiing", "paragliding", "valley", "canyon", "safari", "waterfalls", "waterfall", "hills", "hill"));
                break;
            case ROMANTIC:
                keywords.addAll(List.of("romantic", "sunset", "candlelight", "view", "views", "couple", "couples", "quiet", "luxury", "private", "honeymoon", "scenic", "lake", "lakes", "palace", "island", "misty", "tea"));
                break;
            case SOCIAL:
                keywords.addAll(List.of("social", "crowd", "party", "event", "events", "nightlife", "bar", "bars", "club", "clubs", "gathering", "tour", "group", "vibrant", "bustling", "street", "market", "cafe", "cafes"));
                break;
            case SPIRITUAL:
                keywords.addAll(List.of("spiritual", "temple", "temples", "church", "churches", "mosque", "shrine", "shrines", "pilgrimage", "sacred", "holy", "peaceful", "calm", "silent", "yoga", "meditation", "ashram", "monastery", "ghat", "ghats"));
                break;
            case CURIOUS:
                keywords.addAll(List.of("curious", "museum", "museums", "history", "historical", "art", "heritage", "learning", "science", "exhibit", "culture", "cultural", "architecture", "monument", "monuments", "fort", "forts", "palace", "palaces", "ancient", "unesco"));
                break;
            case CELEBRATORY:
                keywords.addAll(List.of("celebratory", "festival", "festivals", "party", "holiday", "feast", "special", "event", "events", "fun", "music", "concert", "nightlife", "vibrant", "broadway", "carnival"));
                break;
            case PEACEFUL:
                keywords.addAll(List.of("peaceful", "quiet", "calm", "silent", "serene", "nature", "forest", "forests", "lake", "lakes", "park", "parks", "valley", "hills", "tea", "garden", "gardens", "misty"));
                break;
            case FOOD_FOCUSED:
                keywords.addAll(List.of("food", "foods", "culinary", "restaurant", "restaurants", "eat", "dining", "cafe", "cafes", "tasting", "cooking", "local", "market", "markets", "street", "cuisine", "spice", "seafood", "sushi", "bakery"));
                break;
            case NATURE_FOCUSED:
                keywords.addAll(List.of("nature", "natural", "forest", "forests", "mountain", "mountains", "hill", "hills", "lake", "lakes", "river", "rivers", "park", "parks", "wildlife", "scenic", "trail", "trails", "green", "woods", "valley", "waterfall", "waterfalls", "tea", "sanctuary", "national", "beach", "beaches", "island", "islands"));
                break;
            case ENERGETIC:
                keywords.addAll(List.of("energetic", "sports", "active", "run", "gym", "fitness", "hike", "hiking", "trek", "trekking", "theme", "park", "adventure", "nightlife", "bustling", "vibrant", "rafting"));
                break;
            case ESCAPE_FROM_STRESS:
                keywords.addAll(List.of("escape", "stress", "relax", "relaxing", "quiet", "private", "remote", "hideaway", "calm", "peaceful", "serene", "misty", "hills", "backwaters", "island", "retreat"));
                break;
            default:
                keywords.add(mood.name().toLowerCase());
                break;
        }
        return keywords;
    }

    private Set<String> extractDestinationTokens(Destination dest) {
        Set<String> keywords = new HashSet<>();
        addTokens(keywords, dest.getName());
        addTokens(keywords, dest.getDescription());
        if (dest.getActivities() != null) {
            for (Activity act : dest.getActivities()) {
                addTokens(keywords, act.getName());
                addTokens(keywords, act.getDescription());
                addTokens(keywords, act.getCategory());
            }
        }
        return keywords;
    }

    private void addTokens(Set<String> target, String text) {
        if (text == null) {
            return;
        }
        for (String word : text.toLowerCase().split("[^a-zA-Z]+")) {
            if (word.length() > 2) {
                target.add(word);
            }
        }
    }

    private double calculateInterestScore(Trip trip, Destination dest) {
        Set<Interest> interests = trip.getInterests();
        if (interests == null || interests.isEmpty()) {
            return 50.0;
        }

        Set<String> destTokens = extractDestinationTokens(dest);
        Set<String> activityCategories = new HashSet<>();
        if (dest.getActivities() != null) {
            for (Activity act : dest.getActivities()) {
                if (act.getCategory() != null) {
                    activityCategories.add(act.getCategory().trim().toUpperCase());
                }
            }
        }

        double totalInterestScore = 0.0;
        for (Interest interest : interests) {
            int strength = 0;

            // Direct or related activity category match
            if (activityCategories.contains(interest.name())) {
                strength += 2;
            } else if (matchesRelatedCategory(interest, activityCategories)) {
                strength += 1;
            }

            // Keyword matches across destination description and activity descriptions
            Set<String> interestKeywords = getKeywordsForInterest(interest);
            long keywordHits = interestKeywords.stream().filter(destTokens::contains).count();
            strength += (int) Math.min(3, keywordHits);

            double score;
            if (strength == 0) {
                score = 15.0;
            } else if (strength == 1) {
                score = 50.0;
            } else if (strength == 2) {
                score = 72.0;
            } else if (strength == 3) {
                score = 86.0;
            } else {
                score = Math.min(100.0, 90.0 + (strength - 3) * 3.0);
            }
            totalInterestScore += score;
        }

        return totalInterestScore / interests.size();
    }

    private boolean matchesRelatedCategory(Interest interest, Set<String> categories) {
        switch (interest) {
            case NIGHTLIFE:
                return categories.contains("SOCIAL");
            case HISTORY:
            case PHOTOGRAPHY:
            case HIDDEN_GEMS:
            case LOCAL_EXPERIENCES:
                return categories.contains("CULTURE");
            case MOUNTAINS:
            case BEACHES:
            case WILDLIFE:
                return categories.contains("NATURE");
            case WELLNESS:
                return categories.contains("RELAXED") || categories.contains("SPIRITUAL");
            default:
                return false;
        }
    }

    private Set<String> getKeywordsForInterest(Interest interest) {
        switch (interest) {
            case NATURE:
                return Set.of("nature", "natural", "park", "lake", "river", "forest", "waterfall", "valley", "scenic", "garden", "botanical");
            case ADVENTURE:
                return Set.of("adventure", "trek", "trekking", "hike", "hiking", "rafting", "paragliding", "ski", "skiing", "safari", "climb", "kayak", "diving");
            case FOOD:
                return Set.of("food", "cuisine", "culinary", "street", "cafe", "cafes", "restaurant", "restaurants", "dining", "market", "spice", "seafood", "sushi", "bakery", "tasting", "chai", "tea");
            case CULTURE:
                return Set.of("culture", "cultural", "museum", "art", "festival", "heritage", "traditional", "architecture", "palace", "dance", "music");
            case HISTORY:
                return Set.of("history", "historical", "heritage", "fort", "palace", "monument", "ancient", "unesco", "empire", "colonial", "ruins", "museum");
            case SHOPPING:
                return Set.of("shopping", "market", "markets", "bazaar", "mall", "boutique", "handicrafts", "souvenir", "souvenirs", "street");
            case NIGHTLIFE:
                return Set.of("nightlife", "club", "clubs", "bar", "bars", "pub", "pubs", "party", "beach", "casino", "broadway", "neon", "evening", "lounge", "social");
            case PHOTOGRAPHY:
                return Set.of("photography", "viewpoint", "viewpoints", "sunset", "sunrise", "scenic", "panorama", "panoramic", "views", "landscape", "picturesque");
            case WILDLIFE:
                return Set.of("wildlife", "safari", "sanctuary", "national", "park", "tiger", "bird", "birds", "elephant", "reserve");
            case BEACHES:
                return Set.of("beach", "beaches", "coast", "coastal", "sea", "ocean", "island", "islands", "sand", "lagoon", "coral", "snorkeling");
            case MOUNTAINS:
                return Set.of("mountain", "mountains", "hill", "hills", "peak", "peaks", "himalayan", "nilgiri", "aravalli", "snow", "valley", "pass", "altitude");
            case SPIRITUAL:
                return Set.of("spiritual", "temple", "temples", "monastery", "ashram", "pilgrimage", "sacred", "holy", "ghat", "shrine", "church", "meditation", "yoga");
            case WELLNESS:
                return Set.of("wellness", "spa", "yoga", "meditation", "ayurveda", "retreat", "relax", "relaxing", "hot", "springs");
            case HIDDEN_GEMS:
                return Set.of("hidden", "offbeat", "quaint", "quiet", "village", "remote", "untouched", "secret", "local");
            case LOCAL_EXPERIENCES:
                return Set.of("local", "village", "market", "street", "craft", "folk", "homestay", "traditional", "authentic");
            default:
                return Set.of(interest.name().toLowerCase());
        }
    }

    private double estimateRoundTripTravelCost(Trip trip, Destination dest, LiveEnrichment live) {
        if (live != null && live.liveFlightCostInr != null) {
            return Math.round(live.liveFlightCostInr / 50.0) * 50.0;
        }
        if (dest.getLatitude() == null || dest.getLongitude() == null) {
            return 0.0;
        }
        Coordinate start = resolveStartingLocation(trip.getStartingLocation());
        if (start == null) {
            return 0.0;
        }

        double distanceKm = (live != null && live.liveRoadDistanceKm != null)
                ? live.liveRoadDistanceKm
                : calculateHaversineDistanceKm(start.latitude, start.longitude, dest.getLatitude(), dest.getLongitude());
        double travelCost;
        if (distanceKm <= 150.0) {
            travelCost = 400.0 + (distanceKm * 5.0);
        } else if (distanceKm <= 600.0) {
            travelCost = 700.0 + (distanceKm * 4.0);
        } else if (distanceKm <= 1500.0) {
            travelCost = 1800.0 + (distanceKm * 4.5);
        } else if (distanceKm <= 3500.0) {
            travelCost = 4500.0 + (distanceKm * 5.0);
        } else {
            travelCost = 15000.0 + (distanceKm * 4.5);
        }

        String nameLower = dest.getName() != null ? dest.getName().toLowerCase() : "";
        if (nameLower.contains("island") || nameLower.contains("andaman") || nameLower.contains("lakshadweep")) {
            travelCost += 2500.0;
        }
        return Math.round(travelCost / 50.0) * 50.0;
    }

    private double estimateTotalCostPerPerson(Trip trip, Destination dest, LiveEnrichment live) {
        int days = (trip.getNumberOfDays() != null && trip.getNumberOfDays() > 0) ? trip.getNumberOfDays() : 1;
        double dailyRate = (live != null && live.liveDailyCostInr != null)
                ? live.liveDailyCostInr
                : (dest.getAverageDailyCost() != null ? dest.getAverageDailyCost() : 0.0);
        double stayAndFood = dailyRate * days;
        return stayAndFood + estimateRoundTripTravelCost(trip, dest, live);
    }

    private double calculateBudgetScore(Trip trip, Destination dest, double estimatedCost) {
        if (trip.getPerPersonBudget() == null || trip.getPerPersonBudget().doubleValue() <= 0) {
            return 50.0;
        }
        if (dest.getAverageDailyCost() == null && estimatedCost <= 0) {
            return 50.0;
        }

        double budget = trip.getPerPersonBudget().doubleValue();

        if (estimatedCost <= budget) {
            return 100.0;
        }

        double flexMultiplier = 1.0;
        if (trip.getBudgetFlexibility() != null) {
            switch (trip.getBudgetFlexibility()) {
                case FIVE_PERCENT:
                    flexMultiplier = 1.05;
                    break;
                case TEN_PERCENT:
                    flexMultiplier = 1.10;
                    break;
                case FLEXIBLE:
                    flexMultiplier = 1.25;
                    break;
                case STRICT:
                default:
                    flexMultiplier = 1.0;
                    break;
            }
        }

        double effectiveBudget = budget * flexMultiplier;
        if (estimatedCost <= effectiveBudget) {
            return 85.0;
        }

        double ratio = estimatedCost / effectiveBudget;
        if (ratio <= 1.25) {
            return 85.0 - ((ratio - 1.0) / 0.25) * 25.0;
        }
        if (ratio <= 2.0) {
            return 60.0 - ((ratio - 1.25) / 0.75) * 35.0;
        }
        return Math.max(5.0, 25.0 - ((ratio - 2.0) * 4.0));
    }

    private double calculateGroupCompatibilityScore(Trip trip, Destination dest) {
        TravellerType type = trip.getTravellerType();
        if (type == null) {
            return 50.0;
        }
        
        String desc = dest.getDescription() != null ? dest.getDescription().toLowerCase() : "";
        double baseline = 70.0;

        if (type == TravellerType.FAMILY || type == TravellerType.PARENTS_WITH_CHILDREN || (trip.getNumberOfChildren() != null && trip.getNumberOfChildren() > 0)) {
            if (desc.contains("family") || desc.contains("kids") || desc.contains("safe") || desc.contains("playground")) {
                baseline = 90.0;
            } else {
                baseline = 60.0;
            }
        } else if (type == TravellerType.COUPLE) {
            if (desc.contains("romantic") || desc.contains("scenic") || desc.contains("couple") || desc.contains("view")) {
                baseline = 90.0;
            } else {
                baseline = 60.0;
            }
        }

        if ((trip.getNumberOfElderly() != null && trip.getNumberOfElderly() > 0) || (trip.getAccessibilityRequirements() != null && !trip.getAccessibilityRequirements().trim().isEmpty())) {
            if (desc.contains("accessible") || desc.contains("elevator") || desc.contains("easy") || desc.contains("flat")) {
                baseline = Math.min(100.0, baseline + 10.0);
            } else {
                baseline = Math.max(30.0, baseline - 20.0);
            }
        }
        
        return baseline;
    }

    private double calculateRatingScore(Destination dest) {
        if (dest.getAverageRating() == null) {
            return 50.0;
        }
        return (dest.getAverageRating() / 5.0) * 100.0;
    }

    private Coordinate resolveStartingLocation(String startingLocation) {
        if (startingLocation == null || startingLocation.trim().isEmpty()) {
            return null;
        }
        String normalized = startingLocation.trim().toLowerCase();
        Coordinate exact = CITIES_COORDINATES.get(normalized);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, Coordinate> entry : CITIES_COORDINATES.entrySet()) {
            String key = entry.getKey();
            if (key.length() <= 3) {
                if (normalized.matches(".*\\b" + java.util.regex.Pattern.quote(key) + "\\b.*")) {
                    return entry.getValue();
                }
            } else if (normalized.contains(key)) {
                return entry.getValue();
            }
        }
        if (liveTravelDataService != null) {
            LiveTravelDataService.GeoPoint geo = liveTravelDataService.geocodeCity(startingLocation);
            if (geo != null) {
                return new Coordinate(geo.getLatitude(), geo.getLongitude());
            }
        }
        return null;
    }

    private double calculateHaversineDistanceKm(double lat1, double lon1, double lat2, double lon2) {
        final int R = 6371; // Earth radius in km
        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lon2 - lon1);
        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2) * Math.sin(lonDistance / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    private double calculateDistanceScore(Trip trip, Destination dest, LiveEnrichment live) {
        if (dest.getLatitude() == null || dest.getLongitude() == null) {
            return 50.0;
        }
        Coordinate start = resolveStartingLocation(trip.getStartingLocation());
        if (start == null) {
            return 50.0;
        }

        double distanceKm = (live != null && live.liveRoadDistanceKm != null)
                ? live.liveRoadDistanceKm
                : calculateHaversineDistanceKm(start.latitude, start.longitude, dest.getLatitude(), dest.getLongitude());
        return scoreDistance(trip, distanceKm);
    }

    private double scoreDistance(Trip trip, double distanceKm) {
        Double maxAllowedDistance = trip.getMaximumTravelDistance();
        if (maxAllowedDistance == null || maxAllowedDistance <= 0) {
            if (distanceKm <= 300.0) {
                return 95.0 - (distanceKm / 300.0) * 10.0;
            }
            if (distanceKm <= 1000.0) {
                return 85.0 - ((distanceKm - 300.0) / 700.0) * 20.0;
            }
            if (distanceKm <= 3000.0) {
                return 65.0 - ((distanceKm - 1000.0) / 2000.0) * 25.0;
            }
            return Math.max(20.0, 40.0 - ((distanceKm - 3000.0) / 7000.0) * 20.0);
        }

        if (distanceKm <= maxAllowedDistance) {
            double ratio = distanceKm / maxAllowedDistance;
            return 100.0 - (ratio * 40.0);
        } else {
            double excessRatio = (distanceKm - maxAllowedDistance) / maxAllowedDistance;
            double score = 60.0 - (excessRatio * 50.0);
            return Math.max(10.0, score);
        }
    }

    private double calculateProfileScore(Trip trip, UserTravelProfile profile) {
        if (profile == null) {
            return 50.0;
        }
        double score = 70.0;
        if (profile.getPreferredTravelPace() != null && profile.getPreferredTravelPace() == trip.getTravelPace()) {
            score += 15.0;
        }
        if (profile.getPreferredTransport() != null && trip.getPreferredTransport() != null 
                && profile.getPreferredTransport().equalsIgnoreCase(trip.getPreferredTransport())) {
            score += 15.0;
        }
        return Math.min(100.0, score);
    }

    private double calculatePaceCompatibilityScore(Trip trip, Destination dest) {
        TravelPace pace = trip.getTravelPace();
        if (pace == null) {
            return 50.0;
        }

        List<Activity> activities = dest.getActivities();
        if (activities == null || activities.isEmpty()) {
            return 50.0;
        }

        int lowCount = 0;
        int medCount = 0;
        int highCount = 0;

        for (Activity act : activities) {
            String energy = act.getEnergyLevel();
            if (energy == null) continue;
            energy = energy.trim().toLowerCase();
            if (energy.contains("low") || energy.contains("relaxed")) {
                lowCount++;
            } else if (energy.contains("high") || energy.contains("active") || energy.contains("packed")) {
                highCount++;
            } else {
                medCount++;
            }
        }

        int total = lowCount + medCount + highCount;
        if (total == 0) return 50.0;

        double score = 50.0;
        double lowRatio = (double) lowCount / total;
        double medRatio = (double) medCount / total;
        double highRatio = (double) highCount / total;

        switch (pace) {
            case RELAXED:
                score = 20.0 + (lowRatio * 80.0) + (medRatio * 40.0) - (highRatio * 30.0);
                break;
            case PACKED:
                score = 20.0 + (highRatio * 80.0) + (medRatio * 40.0) - (lowRatio * 30.0);
                break;
            case BALANCED:
                score = 20.0 + (medRatio * 80.0) + ((1.0 - Math.abs(lowRatio - highRatio)) * 40.0);
                break;
        }

        return Math.max(0.0, Math.min(100.0, score));
    }
}
