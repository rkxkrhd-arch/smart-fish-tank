// 실제로는 GET /species 응답(marine_species)으로 대체될 값.
export type OnboardingSpecies = { id: string; name: string };

export const ONBOARDING_SPECIES: OnboardingSpecies[] = [
  { id: "clownfish", name: "흰동가리" },
  { id: "blue-tang", name: "블루탱" },
  { id: "yellow-tang", name: "옐로우탱" },
  { id: "mandarinfish", name: "만다린피시" },
  { id: "firefish", name: "파이어피시" },
  { id: "damselfish", name: "담셀피시" },
  { id: "royal-gramma", name: "로열그라마" },
  { id: "lionfish", name: "라이언피시" },
  { id: "bannerfish", name: "배너피시" },
  { id: "seahorse", name: "해마" },
];

export const DEFAULT_SALINITY = "1.023";

export const DEFAULT_CAPACITY = "60";

export const DEFAULT_SELECTED_SPECIES_IDS: string[] = [
  "clownfish",
  "yellow-tang",
  "firefish",
];

export const DEFAULT_SPECIES_COUNTS: Record<string, number> = {
  clownfish: 2,
  "yellow-tang": 3,
  firefish: 4,
};
