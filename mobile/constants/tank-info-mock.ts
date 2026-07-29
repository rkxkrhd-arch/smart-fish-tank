export type FishEntry = { id: string; species: string; count: number };

export const SPECIES_DB: string[] = [
  "구피",
  "네온테트라",
  "베타",
  "금붕어",
  "엔젤피시",
  "구라미",
  "몰리",
  "플래티",
  "코리도라스",
  "디스커스",
];

export const INITIAL_TANK_FISH: FishEntry[] = [
  { id: "1", species: "구피", count: 8 },
  { id: "2", species: "네온테트라", count: 4 },
  { id: "3", species: "베타", count: 2 },
];
