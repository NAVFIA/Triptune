package com.triptune.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.triptune.backend.dto.recommendation.DestinationRecommendationResponse;
import com.triptune.backend.entity.Activity;
import com.triptune.backend.entity.Destination;
import com.triptune.backend.entity.Trip;
import com.triptune.backend.entity.User;
import com.triptune.backend.enums.Interest;
import com.triptune.backend.enums.Mood;
import com.triptune.backend.repository.DestinationRepository;
import com.triptune.backend.repository.TripRepository;
import com.triptune.backend.repository.UserInteractionRepository;
import com.triptune.backend.repository.UserRepository;
import com.triptune.backend.repository.UserTravelProfileRepository;

@ExtendWith(MockitoExtension.class)
public class DestinationRecommendationServiceTest {

    @Mock
    private TripRepository tripRepository;

    @Mock
    private DestinationRepository destinationRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserTravelProfileRepository profileRepository;

    @Mock
    private UserInteractionRepository userInteractionRepository;

    @Mock
    private LiveTravelDataService liveTravelDataService;

    @InjectMocks
    private DestinationRecommendationService recommendationService;

    private User mockUser;

    @BeforeEach
    public void setup() {
        mockUser = User.builder().id(1L).email("test@example.com").fullName("Test User").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("test@example.com", "password")
        );
    }

    @Test
    public void testRecommendationReturnsSortedResultsAndExcludesInactive() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));
        
        Trip mockTrip = Trip.builder()
                .id(100L)
                .createdBy(mockUser)
                .numberOfDays(5)
                .perPersonBudget(new BigDecimal("1000"))
                .build();
                
        when(tripRepository.findByIdAndCreatedById(100L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination d1 = Destination.builder().id(1L).name("Dest1").active(true).averageDailyCost(200.0).averageRating(4.5).build();
        Destination d2 = Destination.builder().id(2L).name("Dest2").active(true).averageDailyCost(100.0).averageRating(4.8).build();
        Destination d3 = Destination.builder().id(3L).name("Dest3").active(false).averageDailyCost(150.0).build(); // Inactive
        
        when(destinationRepository.findAll()).thenReturn(Arrays.asList(d1, d2, d3));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(100L);
        
        assertNotNull(results);
        assertEquals(2, results.size()); // Excludes inactive
        
        // Dest2 is cheaper and higher rated, should be first
        assertEquals(2L, results.get(0).getDestinationId());
        assertEquals(1L, results.get(1).getDestinationId());
        
        assertTrue(results.get(0).getOverallScore() >= results.get(1).getOverallScore());
    }

    @Test
    public void testRecommendationRespectsBudget() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));
        
        Trip mockTrip = Trip.builder()
                .id(100L)
                .createdBy(mockUser)
                .numberOfDays(5)
                .perPersonBudget(new BigDecimal("500")) // Max 500
                .build();
                
        when(tripRepository.findByIdAndCreatedById(100L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination cheap = Destination.builder().id(1L).name("Cheap").active(true).averageDailyCost(80.0).build(); // 400 total
        Destination expensive = Destination.builder().id(2L).name("Expensive").active(true).averageDailyCost(300.0).build(); // 1500 total
        
        when(destinationRepository.findAll()).thenReturn(Arrays.asList(cheap, expensive));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(100L);
        
        assertEquals(2, results.size());
        
        DestinationRecommendationResponse cheapRec = results.stream().filter(r -> r.getDestinationId() == 1L).findFirst().get();
        DestinationRecommendationResponse expRec = results.stream().filter(r -> r.getDestinationId() == 2L).findFirst().get();
        
        // Budget score should be higher for cheap
        assertTrue(cheapRec.getBudgetMatchScore() > expRec.getBudgetMatchScore());
        // Expensive should have risk listed
        assertFalse(expRec.getPossibleRisks().isEmpty());
    }

    @Test
    public void testRecommendationDifferentiatesMoodInterestsAndDistance() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));

        Trip mockTrip = Trip.builder()
                .id(101L)
                .createdBy(mockUser)
                .startingLocation("Coimbatore")
                .numberOfDays(3)
                .perPersonBudget(new BigDecimal("4000"))
                .moods(Set.of(Mood.ADVENTUROUS, Mood.NATURE_FOCUSED))
                .interests(Set.of(Interest.FOOD, Interest.NIGHTLIFE))
                .build();

        when(tripRepository.findByIdAndCreatedById(101L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination nearbyMatch = Destination.builder()
                .id(1L)
                .name("Goa")
                .description("Vibrant beach destination with nightlife, seafood cafes, water sports, nature trails, and adventure.")
                .latitude(15.2993)
                .longitude(74.1240)
                .averageDailyCost(2000.0)
                .averageRating(4.8)
                .active(true)
                .activities(List.of(
                        Activity.builder().id(10L).name("Beach Nightlife Club").category("SOCIAL").description("Vibrant party and bars").build(),
                        Activity.builder().id(11L).name("Seafood Street Food Tour").category("FOOD").description("Local dining and market").build(),
                        Activity.builder().id(12L).name("Waterfall Trek").category("ADVENTURE").description("Nature forest hiking").build()
                ))
                .build();

        Destination farMismatch = Destination.builder()
                .id(2L)
                .name("Grand Canyon")
                .description("A canyon in Arizona.")
                .latitude(36.0544)
                .longitude(-112.1401)
                .averageDailyCost(10200.0)
                .averageRating(4.8)
                .active(true)
                .activities(List.of(
                        Activity.builder().id(20L).name("Rim Walk").category("NATURE").description("Scenic viewpoint").build()
                ))
                .build();

        when(destinationRepository.findAll()).thenReturn(Arrays.asList(farMismatch, nearbyMatch));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(101L);

        assertEquals(2, results.size());
        assertEquals(1L, results.get(0).getDestinationId());
        assertTrue(results.get(0).getOverallScore() > results.get(1).getOverallScore() + 15.0);
        assertTrue(results.get(0).getMoodMatchScore() >= 70.0);
        assertTrue(results.get(0).getInterestMatchScore() >= 70.0);
        assertTrue(results.get(0).getDistanceConvenienceScore() > results.get(1).getDistanceConvenienceScore());
        assertTrue(results.get(0).getBudgetMatchScore() > results.get(1).getBudgetMatchScore());
        assertTrue(results.get(0).getEstimatedCostPerPerson().compareTo(results.get(1).getEstimatedCostPerPerson()) < 0);
    }

    @Test
    public void testRecommendationExcludesStartingCityAndIncludesTravelCost() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));

        Trip mockTrip = Trip.builder()
                .id(102L)
                .createdBy(mockUser)
                .startingLocation("Coimbatore")
                .numberOfDays(4)
                .perPersonBudget(new BigDecimal("10000"))
                .moods(Set.of(Mood.NATURE_FOCUSED))
                .build();

        when(tripRepository.findByIdAndCreatedById(102L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination sameCity = Destination.builder()
                .id(1L).name("Coimbatore").latitude(11.0168).longitude(76.9558)
                .averageDailyCost(2000.0).averageRating(4.2).active(true).build();
        Destination ooty = Destination.builder()
                .id(2L).name("Ooty").description("Misty Nilgiri hills and lakes").latitude(11.4102).longitude(76.6950)
                .averageDailyCost(2300.0).averageRating(4.5).active(true).build();
        Destination neilIsland = Destination.builder()
                .id(3L).name("Neil Island").description("Peaceful island beaches and nature").latitude(11.8322).longitude(93.0531)
                .averageDailyCost(3600.0).averageRating(4.5).active(true).build();

        when(destinationRepository.findAll()).thenReturn(Arrays.asList(sameCity, neilIsland, ooty));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(102L);

        assertEquals(2, results.size());
        assertEquals("Ooty", results.get(0).getDestinationName());
        assertTrue(results.get(0).getEstimatedCostPerPerson().compareTo(results.get(1).getEstimatedCostPerPerson()) < 0);
        assertTrue(results.get(0).getBudgetMatchScore() > results.get(1).getBudgetMatchScore());
    }

    @Test
    public void testLiveTravelApiEnrichmentOverridesEstimatesWhenAvailable() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));

        Trip mockTrip = Trip.builder()
                .id(103L)
                .createdBy(mockUser)
                .startingLocation("Pollachi")
                .numberOfDays(3)
                .perPersonBudget(new BigDecimal("12000"))
                .moods(Set.of(Mood.NATURE_FOCUSED))
                .build();

        when(tripRepository.findByIdAndCreatedById(103L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination ooty = Destination.builder()
                .id(2L).name("Ooty").country("India").description("Nilgiri hills and lakes")
                .latitude(11.4102).longitude(76.6950).averageDailyCost(2500.0).averageRating(4.5).active(true).build();

        when(destinationRepository.findAll()).thenReturn(List.of(ooty));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        when(liveTravelDataService.geocodeCity("Pollachi"))
                .thenReturn(new LiveTravelDataService.GeoPoint(10.6609, 77.0048));
        when(liveTravelDataService.getDrivingRoute(any(Double.class), any(Double.class), any(Double.class), any(Double.class), any(Double.class)))
                .thenReturn(new LiveTravelDataService.RouteInfo(125.0, 3.2, true, "OSRM"));
        when(liveTravelDataService.isAmadeusConfigured()).thenReturn(true);
        when(liveTravelDataService.getAmadeusHotelDailyRateInr("Ooty", 11.4102, 76.6950, null, null))
                .thenReturn(1800.0);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(103L);

        assertEquals(1, results.size());
        DestinationRecommendationResponse rec = results.get(0);
        assertEquals(new BigDecimal("7950"), rec.getEstimatedCostPerPerson()); // (1800 + 500)*3 + round(400 + 125*5 -> 1050) = 6900 + 1050 = 7950
        assertTrue(rec.getRecommendationReasons().stream().anyMatch(r -> r.contains("Live road route (OSRM)")));
        assertTrue(rec.getRecommendationReasons().stream().anyMatch(r -> r.contains("live Amadeus")));
    }

    @Test
    public void testSerpApiEnrichmentOverridesEstimatesWhenConfigured() {
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(mockUser));

        Trip mockTrip = Trip.builder()
                .id(104L)
                .createdBy(mockUser)
                .startingLocation("Coimbatore")
                .numberOfDays(3)
                .perPersonBudget(new BigDecimal("10000"))
                .moods(Set.of(Mood.NATURE_FOCUSED))
                .build();

        when(tripRepository.findByIdAndCreatedById(104L, 1L)).thenReturn(Optional.of(mockTrip));
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userInteractionRepository.findAll()).thenReturn(Collections.emptyList());

        Destination ooty = Destination.builder()
                .id(2L).name("Ooty").country("India").description("Nilgiri hills and lakes")
                .latitude(11.4102).longitude(76.6950).averageDailyCost(2500.0).averageRating(4.5).active(true).build();

        when(destinationRepository.findAll()).thenReturn(List.of(ooty));
        when(tripRepository.save(any())).thenReturn(mockTrip);

        when(liveTravelDataService.getDrivingRoute(any(Double.class), any(Double.class), any(Double.class), any(Double.class), any(Double.class)))
                .thenReturn(new LiveTravelDataService.RouteInfo(101.0, 1.9, true, "OSRM"));
        when(liveTravelDataService.isSerpApiConfigured()).thenReturn(true);
        when(liveTravelDataService.getSerpApiHotelDailyRateInr("Ooty", "India", null, null))
                .thenReturn(1500.0);

        List<DestinationRecommendationResponse> results = recommendationService.recommendDestinationsForTrip(104L);

        assertEquals(1, results.size());
        DestinationRecommendationResponse rec = results.get(0);
        // (1500 + 500)*3 + round(400 + 101*5 -> 900) = 6000 + 900 = 6900
        assertEquals(new BigDecimal("6900"), rec.getEstimatedCostPerPerson());
        assertTrue(rec.getRecommendationReasons().stream().anyMatch(r -> r.contains("SerpApi")));
    }
}
