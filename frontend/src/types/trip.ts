import type {
  BudgetFlexibility,
  Interest,
  Mood,
  TravelPace,
  TravellerType,
} from '../constants/tripEnums';

export interface SelectedDestinationSummary {
  id: number;
  name: string;
  state?: string;
  country: string;
  description?: string;
  imageUrl?: string;
  averageDailyCost?: number;
  bestSeason?: string;
  averageRating?: number;
  active?: boolean;
  minimumRecommendedDays?: number;
  maximumRecommendedDays?: number;
}

export interface Trip {
  tripId: number;
  creatorUserId: number;
  creatorFullName: string;
  creatorEmail?: string;
  tripName: string;
  startingLocation: string;
  startDate: string;
  endDate: string;
  numberOfDays: number;
  numberOfTravellers: number;
  numberOfAdults?: number;
  numberOfChildren?: number;
  numberOfElderly?: number;
  travellerType?: string;
  travelPace?: string;
  moods?: string[];
  interests?: string[];
  totalBudget?: number;
  perPersonBudget?: number;
  budgetFlexibility?: string;
  preferredTransport?: string;
  maximumTravelDistance?: number;
  dietaryPreferences?: string;
  accessibilityRequirements?: string;
  activitiesToAvoid?: string;
  preferredWakeUpTime?: string;
  preferredSleepTime?: string;
  crowdTolerance?: number;
  maximumWalkingDistance?: number;
  selectedDestination?: SelectedDestinationSummary;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
}

export interface TripCreateRequest {
  tripName: string;
  startingLocation: string;
  startDate: string;
  endDate: string;
  numberOfTravellers: number;
  travellerType: TravellerType;
  travelPace: TravelPace;
  moods: Mood[];
  interests: Interest[];
  perPersonBudget: number;
  numberOfAdults?: number;
  numberOfChildren?: number;
  numberOfElderly?: number;
  preferredTransport?: string;
  maximumTravelDistance?: number;
  crowdTolerance?: number;
  maximumWalkingDistance?: number;
  budgetFlexibility?: BudgetFlexibility;
}

export interface ItineraryActivity {
  id: number;
  name: string;
  description?: string;
  durationMinutes: number;
  estimatedCost: number;
  timeSlot: string;
  startTime: string;
  category?: string;
}

export interface ItineraryDay {
  dayNumber: number;
  date: string;
  activities: ItineraryActivity[];
}

export interface Itinerary {
  tripId: number;
  destinationId: number;
  destinationName: string;
  numberOfDays: number;
  numberOfTravellers: number;
  totalEstimatedCost: number;
  days: ItineraryDay[];
}
