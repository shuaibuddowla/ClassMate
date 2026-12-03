"use client";

import { useEffect, useState, useRef, useMemo, useCallback } from "react";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import "./transit.css";
import { REAL_STREET_POLYLINE } from "./transit-route-data";
import {
  GPS_IMEI_TO_BUS,
  KNOWN_BUS_INFO,
  MBSTU_BUS_SCHEDULES,
  type MbstuBusSchedule,
  computeNextDeparture,
  getTangailMinutes,
} from "@/lib/transit-data";
import {
  Bus,
  Layers,
  MapPin,
  LocateFixed,
  Navigation,
  Play,
  Square,
  Search,
  List,
  Map as MapIcon,
  X,
  PhoneCall,
  Clock,
  Bell,
  BellOff,
  Compass,
} from "lucide-react";

export interface MbstuBusData {
  id: string;
  nameBn: string;
  nameEn: string;
  lat: number;
  lon: number;
  speed: number;
  heading: number;
  hasDirection?: boolean;
  routeName: string;
  status: string;
  color: string;
  isDriving: boolean;
  lastUpdated?: string;
  lastUpdatedMs?: number;
}

export interface CorridorStation {
  id: string;
  name: string;
  nameBn: string;
  lat: number;
  lon: number;
  order: number;
  isCampus: boolean;
}

export { KNOWN_BUS_INFO };

export const CORRIDOR_MILESTONES_KM: number[] = [
  0.0, 0.29, 0.42, 0.52, 0.68, 0.88, 0.99, 1.12, 1.52, 1.71,
  2.02, 2.9, 3.03, 3.47, 3.83, 4.58, 4.86, 5.19, 5.33, 5.83,
  6.11, 6.42, 6.59, 6.63, 6.68, 7.41, 8.24, 8.41,
];

export const CORRIDOR_STATIONS: CorridorStation[] = [
  { id: "mukto_mancho", name: "Mukto Mancho Bus Stop", nameBn: "মুক্তমঞ্চ বাস স্টপ", lat: 24.2351628, lon: 89.8903235, order: 1, isCampus: true },
  { id: "ab1", name: "Academic Building-1", nameBn: "একাডেমিক ভবন-১", lat: 24.237612, lon: 89.890614, order: 2, isCampus: true },
  { id: "bangabandhu_hall", name: "Bangabandhu Hall", nameBn: "বঙ্গবন্ধু হল", lat: 24.238769, lon: 89.890772, order: 3, isCampus: true },
  { id: "mannan_hall", name: "Mannan Hall", nameBn: "মান্নান হল", lat: 24.2388189, lon: 89.8914966, order: 4, isCampus: true },
  { id: "ab2", name: "Academic Building-2", nameBn: "একাডেমিক ভবন-২", lat: 24.2375223, lon: 89.8919773, order: 5, isCampus: true },
  { id: "fifth_gate", name: "Fifth Gate", nameBn: "পঞ্চম গেট", lat: 24.2358444, lon: 89.8921924, order: 6, isCampus: true },
  { id: "prottoi_71", name: "Prottoi-71", nameBn: "প্রত্যয়-৭১", lat: 24.2348539, lon: 89.8922845, order: 7, isCampus: true },
  { id: "first_gate", name: "First Gate", nameBn: "প্রথম গেট", lat: 24.2336866, lon: 89.8924726, order: 8, isCampus: true },
  { id: "arif_nagar", name: "Arif Nagar", nameBn: "আরিফ নগর", lat: 24.2339655, lon: 89.8963754, order: 9, isCampus: false },
  { id: "shena_nagar", name: "Shena Nagar", nameBn: "সেনা নগর", lat: 24.2340554, lon: 89.8982729, order: 10, isCampus: false },
  { id: "kagmari_more", name: "Kagmari More", nameBn: "কাগমারী মোড়", lat: 24.2343881, lon: 89.9010761, order: 11, isCampus: false },
  { id: "kagmari_bridge_1", name: "Kagmari Bridge-1", nameBn: "কাগমারী ব্রিজ-১", lat: 24.241571, lon: 89.9044815, order: 12, isCampus: false },
  { id: "kagmari_bridge_2", name: "Kagmari Bridge-2", nameBn: "কাগমারী ব্রিজ-২", lat: 24.2416603, lon: 89.9057177, order: 13, isCampus: false },
  { id: "baby_stand", name: "Baby Stand", nameBn: "বেবি স্ট্যান্ড", lat: 24.2431396, lon: 89.9096431, order: 14, isCampus: false },
  { id: "shantikunja", name: "Shantikunja More", nameBn: "শান্তিকুঞ্জ মোড়", lat: 24.2437113, lon: 89.9131581, order: 15, isCampus: false },
  { id: "nirala_more", name: "Nirala More", nameBn: "নিরালা মোড়", lat: 24.2502948, lon: 89.9141733, order: 16, isCampus: false },
  { id: "boro_kalibari", name: "Boro Kalibari More", nameBn: "বড় কালীবাড়ি মোড়", lat: 24.2513898, lon: 89.9167214, order: 17, isCampus: false },
  { id: "puraton_stand", name: "Puraton Bus Stand", nameBn: "পুরাতন বাস স্ট্যান্ড", lat: 24.2515237, lon: 89.919761, order: 18, isCampus: false },
  { id: "registry_para", name: "Registry Para Road", nameBn: "রেজিস্ট্রি পাড়া রোড", lat: 24.2525991, lon: 89.9203629, order: 19, isCampus: false },
  { id: "kumudini_gate", name: "Kumudini College Gate", nameBn: "কুমুদিনী কলেজ গেট", lat: 24.2568615, lon: 89.921823, order: 20, isCampus: false },
  { id: "cnb_more", name: "C & B More", nameBn: "সি অ্যান্ড বি মোড়", lat: 24.2593741, lon: 89.9220221, order: 21, isCampus: false },
  { id: "baitun_nur", name: "Baitun Nur Mosque Mor", nameBn: "বায়তুন নূর মসজিদ মোড়", lat: 24.2621358, lon: 89.9223621, order: 22, isCampus: false },
  { id: "kazi_nazrul", name: "Kazi-Nazrul Sarani", nameBn: "কাজী নজরুল সরণি", lat: 24.2634321, lon: 89.9228288, order: 23, isCampus: false },
  { id: "district_stop", name: "District Bus Stop", nameBn: "ডিস্ট্রিক্ট বাস স্টপ", lat: 24.263626, lon: 89.922557, order: 24, isCampus: false },
  { id: "dc_lake", name: "DC Lake Bus Stop", nameBn: "ডিসি লেক বাস স্টপ", lat: 24.2640217, lon: 89.9222622, order: 25, isCampus: false },
  { id: "bottola", name: "Bottola Road", nameBn: "বটতলা রোড", lat: 24.259789, lon: 89.918633, order: 26, isCampus: false },
  { id: "taltola", name: "Taltola-Shimultoli", nameBn: "তালতলা-শিমুলতলী", lat: 24.253147, lon: 89.915113, order: 27, isCampus: false },
  { id: "pouro_uddan", name: "Pouro Uddan", nameBn: "পৌর উদ্যান", lat: 24.251748, lon: 89.914588, order: 28, isCampus: false },
];

const CAMPUS_CENTER: [number, number] = [24.236, 89.8915];

function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371000;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180) *
      Math.cos((lat2 * Math.PI) / 180) *
      Math.sin(dLon / 2) *
      Math.sin(dLon / 2);
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function findNearestStop(lat: number, lon: number): { station: CorridorStation; distanceM: number } {
  let best = CORRIDOR_STATIONS[0];
  let bestDist = Infinity;
  for (const s of CORRIDOR_STATIONS) {
    const d = haversineMeters(lat, lon, s.lat, s.lon);
    if (d < bestDist) {
      bestDist = d;
      best = s;
    }
  }
  return { station: best, distanceM: Math.round(bestDist) };
}

function buildSeedFleet(): MbstuBusData[] {
  return Object.entries(KNOWN_BUS_INFO).map(([id, info], idx) => ({
    id,
    nameBn: info.nameBn,
    nameEn: info.nameEn,
    lat: 24.2351 + idx * 0.00018,
    lon: 89.8916 + (idx % 3) * 0.00015,
    speed: 0,
    heading: 0,
    hasDirection: false,
    routeName: info.defaultRoute,
    status: "Campus Standby",
    color: info.color,
    isDriving: false,
  }));
}

function nativeBridge(): Record<string, ((...args: any[]) => any) | undefined> | null {
  if (typeof window === "undefined") return null;
  return (window as any).ClassMateNativeBridge ?? null;
}

function hapticTick() {
  try {
    nativeBridge()?.vibrateTick?.();
  } catch {}
}

export function Transit({ ctx: _ctx }: { ctx?: unknown } = {}) {
  const [fleet, setFleet] = useState<MbstuBusData[]>(() => buildSeedFleet());
  const [imeiMap, setImeiMap] = useState<Record<string, string>>(GPS_IMEI_TO_BUS);
  const [busInfoMap, setBusInfoMap] = useState<Record<string, { nameBn: string; nameEn: string; color: string; defaultRoute: string }>>(KNOWN_BUS_INFO);
  const [schedulesMap, setSchedulesMap] = useState<Record<string, MbstuBusSchedule>>(MBSTU_BUS_SCHEDULES);

  const imeiMapRef = useRef(imeiMap);
  const busInfoMapRef = useRef(busInfoMap);
  useEffect(() => {
    imeiMapRef.current = imeiMap;
  }, [imeiMap]);
  useEffect(() => {
    busInfoMapRef.current = busInfoMap;
  }, [busInfoMap]);

  const [viewMode, setViewMode] = useState<"list" | "map">(() => {
    if (typeof window === "undefined") return "list";
    const params = new URLSearchParams(window.location.search);
    return params.get("view") === "map" ? "map" : "list";
  });
  const [isDesktop, setIsDesktop] = useState(false);
  const [selectedBusId, setSelectedBusId] = useState<string | null>(() => {
    if (typeof window === "undefined") return null;
    const params = new URLSearchParams(window.location.search);
    const bus = params.get("bus")?.trim().toUpperCase();
    return bus ? (bus.startsWith("SB") ? bus : `SB${bus}`) : null;
  });

  const [wsStatus, setWsStatus] = useState<"connecting" | "connected" | "disconnected">("connecting");
  const [isDemoMode, setIsDemoMode] = useState(false);
  const [mapStyle, setMapStyle] = useState<"street" | "satellite">("street");
  const [searchQuery, setSearchQuery] = useState("");
  const [filterMode, setFilterMode] = useState<"all" | "moving" | "standby">("all");
  const [clockNow, setClockNow] = useState(() => Date.now());
  const [alertMap, setAlertMap] = useState<Record<string, boolean>>({});
  const [userPos, setUserPos] = useState<[number, number] | null>(null);

  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const tileLayerRef = useRef<L.TileLayer | null>(null);
  const busMarkersRef = useRef<Record<string, L.Marker>>({});
  const userMarkerRef = useRef<L.CircleMarker | null>(null);
  const readySignaledRef = useRef(false);

  // Responsive breakpoint check
  useEffect(() => {
    const update = () => setIsDesktop(window.innerWidth >= 900);
    update();
    window.addEventListener("resize", update);
    return () => window.removeEventListener("resize", update);
  }, []);

  // Clock tick every 15s for live schedule countdowns
  useEffect(() => {
    const t = setInterval(() => setClockNow(Date.now()), 15_000);
    return () => clearInterval(t);
  }, []);

  // Signal Android WebView ready & expose global hooks
  useEffect(() => {
    if (!readySignaledRef.current) {
      readySignaledRef.current = true;
      try {
        nativeBridge()?.onMapReady?.();
      } catch {}
    }

    (window as any).__classmateSelectBus = (busId: string) => {
      const normalized = busId.trim().toUpperCase();
      setSelectedBusId(normalized);
      setViewMode("map");
    };

    (window as any).__classmateTransitGoBack = () => {
      if (selectedBusId) {
        setSelectedBusId(null);
      } else {
        setViewMode("list");
      }
    };

    return () => {
      delete (window as any).__classmateSelectBus;
      delete (window as any).__classmateTransitGoBack;
    };
  }, [selectedBusId]);

  useEffect(() => {
    try {
      nativeBridge()?.setCanGoBack?.(Boolean(selectedBusId) || viewMode === "map");
    } catch {}
  }, [selectedBusId, viewMode]);

  // Fetch live bus names + schedule from transport.mbstu.ac.bd with localStorage cache
  useEffect(() => {
    let active = true;
    try {
      const cachedNames = localStorage.getItem("classmate_mbstu_bus_names");
      if (cachedNames) {
        const parsed = JSON.parse(cachedNames);
        if (parsed?.imeiMap) setImeiMap(parsed.imeiMap);
        if (parsed?.infoMap) setBusInfoMap(parsed.infoMap);
      }
      const cachedSched = localStorage.getItem("classmate_mbstu_bus_schedules");
      if (cachedSched) {
        setSchedulesMap(JSON.parse(cachedSched));
      }
    } catch {}

    const syncRemoteMetadata = async () => {
      try {
        const res = await fetch("https://transport.mbstu.ac.bd/api/bus-names/");
        if (res.ok) {
          const json = await res.json();
          if (json?.success && Array.isArray(json.data)) {
            const nextImei = { ...GPS_IMEI_TO_BUS };
            const nextInfo = { ...KNOWN_BUS_INFO };
            json.data.forEach((b: any) => {
              const busNo = String(b.busNo || "").trim().toUpperCase();
              const gpsNo = String(b.gpsNo || "").trim();
              const busName = String(b.busName || "").trim();
              if (gpsNo && busNo) nextImei[gpsNo] = busNo;
              if (busNo) {
                nextInfo[busNo] = {
                  ...(nextInfo[busNo] || { color: "#0ea5e9", defaultRoute: "MBSTU Corridor" }),
                  nameBn: busName || nextInfo[busNo]?.nameBn || busNo,
                  nameEn: nextInfo[busNo]?.nameEn || busNo,
                };
              }
            });
            if (active) {
              setImeiMap(nextImei);
              setBusInfoMap(nextInfo);
              try {
                localStorage.setItem("classmate_mbstu_bus_names", JSON.stringify({ imeiMap: nextImei, infoMap: nextInfo }));
              } catch {}
            }
          }
        }
      } catch {}

      try {
        const res = await fetch("https://transport.mbstu.ac.bd/api/bus-schedule/", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ status: "success" }),
        });
        if (res.ok) {
          const json = await res.json();
          if (json?.status === "success" && Array.isArray(json.data)) {
            const nowMin = getTangailMinutes();
            const nextSched: Record<string, MbstuBusSchedule> = { ...MBSTU_BUS_SCHEDULES };
            json.data.forEach((b: any) => {
              const busNo = String(b.busNo || "").trim().toUpperCase();
              if (!busNo) return;
              const fromNext = computeNextDeparture(b.campusToDistrict, nowMin);
              const toNext = computeNextDeparture(b.districtToCampus, nowMin);
              nextSched[busNo] = {
                busId: busNo,
                nameBn: String(b.busName || "").trim() || nextSched[busNo]?.nameBn || busNo,
                fromCampus: fromNext.str,
                toCampus: toNext.str,
                fromCampusMin: fromNext.min,
                toCampusMin: toNext.min,
                campusToDistrict: Array.isArray(b.campusToDistrict) ? b.campusToDistrict : [],
                districtToCampus: Array.isArray(b.districtToCampus) ? b.districtToCampus : [],
                pilotContact: String(b.pilotContact || "").trim(),
              };
            });
            if (active) {
              setSchedulesMap(nextSched);
              try {
                localStorage.setItem("classmate_mbstu_bus_schedules", JSON.stringify(nextSched));
              } catch {}
            }
          }
        }
      } catch {}
    };

    syncRemoteMetadata();
    const timer = setInterval(syncRemoteMetadata, 5 * 60 * 1000);
    return () => {
      active = false;
      clearInterval(timer);
    };
  }, []);

  // Demo simulation loop
  useEffect(() => {
    if (!isDemoMode) return;
    setWsStatus("connected");
    let step = 0;
    const timer = setInterval(() => {
      step = (step + 1) % REAL_STREET_POLYLINE.length;
      const [lat, lon] = REAL_STREET_POLYLINE[step];
      const [nextLat, nextLon] = REAL_STREET_POLYLINE[(step + 1) % REAL_STREET_POLYLINE.length];
      const heading = ((Math.atan2(nextLon - lon, nextLat - lat) * 180) / Math.PI + 360) % 360;
      const now = Date.now();
      setFleet((prev) =>
        prev.map((bus) =>
          bus.id === "SB0003" || bus.id === "SB0002"
            ? {
                ...bus,
                lat: bus.id === "SB0003" ? lat : REAL_STREET_POLYLINE[(step + 25) % REAL_STREET_POLYLINE.length][0],
                lon: bus.id === "SB0003" ? lon : REAL_STREET_POLYLINE[(step + 25) % REAL_STREET_POLYLINE.length][1],
                speed: bus.id === "SB0003" ? 32 : 26,
                heading,
                hasDirection: true,
                isDriving: true,
                status: "Demo Simulation",
                lastUpdatedMs: now,
                lastUpdated: new Date(now).toISOString(),
              }
            : bus
        )
      );
    }, 550);
    return () => clearInterval(timer);
  }, [isDemoMode]);

  // Live Socket.IO (Engine.IO v4) connection using refs so updates never drop
  useEffect(() => {
    if (isDemoMode) return;
    let disposed = false;
    let ws: WebSocket | null = null;
    let reconnectTimer: ReturnType<typeof setTimeout> | null = null;

    const connect = () => {
      if (disposed) return;
      try {
        setWsStatus("connecting");
        ws = new WebSocket("wss://transport.mbstu.ac.bd/socket.io/?EIO=4&transport=websocket");

        ws.onmessage = (event) => {
          if (disposed) return;
          const msg = typeof event.data === "string" ? event.data : "";
          if (!msg) return;

          if (msg.startsWith("0")) {
            try {
              ws?.send("40");
            } catch {}
            setWsStatus("connected");
            return;
          }
          if (msg === "2") {
            try {
              ws?.send("3");
            } catch {}
            return;
          }
          if (msg.startsWith("40")) {
            setWsStatus("connected");
            return;
          }
          if (msg.startsWith("42")) {
            try {
              const parsed = JSON.parse(msg.slice(2));
              if (!Array.isArray(parsed) || parsed.length < 2) return;
              const [eventName, rawData] = parsed;
              if (
                eventName !== "flutter-bus-data" &&
                eventName !== "studentGpsData" &&
                eventName !== "student-gps-data"
              ) {
                return;
              }
              const packets = Array.isArray(rawData) ? rawData : [rawData];
              const now = Date.now();

              setFleet((prev) => {
                const map = new Map<string, MbstuBusData>();
                prev.forEach((b) => map.set(b.id, b));

                packets.forEach((raw: any) => {
                  if (!raw) return;
                  const lat = Number(raw.lat ?? raw.latitude);
                  const lon = Number(raw.lon ?? raw.long ?? raw.longitude);
                  if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < 20 || lat > 28 || lon < 85 || lon > 95) {
                    return;
                  }
                  const rawKey = String(raw.busNo ?? raw.bus_id ?? raw.busId ?? raw.imei ?? raw.gpsNo ?? raw.id ?? "").trim();
                  if (!rawKey) return;
                  const resolvedId = (imeiMapRef.current[rawKey] || rawKey).toUpperCase();
                  if (!resolvedId.startsWith("SB")) return;

                  const info = busInfoMapRef.current[resolvedId] || {
                    nameBn: resolvedId,
                    nameEn: resolvedId,
                    color: "#0ea5e9",
                    defaultRoute: "MBSTU Corridor",
                  };
                  const speedVal = Math.max(0, Math.round(Number(raw.speed ?? 0)));
                  const headingVal = Number(raw.heading ?? raw.course ?? raw.angle ?? 0);
                  const isDriving = speedVal >= 3;

                  map.set(resolvedId, {
                    id: resolvedId,
                    nameBn: info.nameBn,
                    nameEn: info.nameEn,
                    lat,
                    lon,
                    speed: speedVal,
                    heading: Number.isFinite(headingVal) ? headingVal : 0,
                    hasDirection: Number.isFinite(headingVal),
                    routeName: String(raw.routeName ?? raw.route_name ?? info.defaultRoute),
                    status: isDriving ? `Moving (${speedVal} km/h)` : "Standby",
                    color: info.color,
                    isDriving,
                    lastUpdatedMs: now,
                    lastUpdated: new Date(now).toISOString(),
                  });
                });

                return Array.from(map.values());
              });
            } catch {}
          }
        };

        ws.onclose = () => {
          if (!disposed) {
            setWsStatus("disconnected");
            reconnectTimer = setTimeout(connect, 4000);
          }
        };
        ws.onerror = () => {
          if (!disposed) setWsStatus("disconnected");
        };
      } catch {
        if (!disposed) {
          setWsStatus("disconnected");
          reconnectTimer = setTimeout(connect, 5000);
        }
      }
    };

    connect();
    return () => {
      disposed = true;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      ws?.close();
    };
  }, [isDemoMode]);

  // Compute live schedule timings for the current Tangail minute
  const activeSchedules = useMemo(() => {
    const currentMin = getTangailMinutes(clockNow);
    const out: Record<string, MbstuBusSchedule> = {};
    Object.entries(schedulesMap).forEach(([id, s]) => {
      const fromNext = computeNextDeparture(s.campusToDistrict, currentMin);
      const toNext = computeNextDeparture(s.districtToCampus, currentMin);
      out[id] = {
        ...s,
        fromCampus: fromNext.str,
        toCampus: toNext.str,
        fromCampusMin: fromNext.min,
        toCampusMin: toNext.min,
      };
    });
    return out;
  }, [schedulesMap, clockNow]);

  // Filtered & sorted fleet (moving buses first)
  const filteredFleet = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return [...fleet]
      .filter((bus) => {
        if (filterMode === "moving" && !bus.isDriving) return false;
        if (filterMode === "standby" && bus.isDriving) return false;
        if (!q) return true;
        return (
          bus.id.toLowerCase().includes(q) ||
          bus.nameBn.toLowerCase().includes(q) ||
          bus.nameEn.toLowerCase().includes(q) ||
          bus.routeName.toLowerCase().includes(q)
        );
      })
      .sort((a, b) => {
        if (a.isDriving !== b.isDriving) return a.isDriving ? -1 : 1;
        return a.id.localeCompare(b.id);
      });
  }, [fleet, searchQuery, filterMode]);

  const movingCount = useMemo(() => fleet.filter((b) => b.isDriving).length, [fleet]);
  const selectedBus = useMemo(() => fleet.find((b) => b.id === selectedBusId) ?? null, [fleet, selectedBusId]);

  const showMap = isDesktop || viewMode === "map";
  const showList = isDesktop || viewMode === "list";

  // Initialize Leaflet map when map pane is mounted
  useEffect(() => {
    if (!showMap || !mapContainerRef.current || mapRef.current) return;

    const map = L.map(mapContainerRef.current, {
      center: CAMPUS_CENTER,
      zoom: 15,
      zoomControl: false,
      attributionControl: false,
    });

    // Corridor route polyline
    L.polyline(REAL_STREET_POLYLINE as [number, number][], {
      color: "#38bdf8",
      weight: 4,
      opacity: 0.78,
    }).addTo(map);

    // 28 Corridor stops
    CORRIDOR_STATIONS.forEach((st) => {
      L.circleMarker([st.lat, st.lon], {
        radius: st.isCampus ? 5 : 4,
        color: "#ffffff",
        weight: 1.5,
        fillColor: st.isCampus ? "#10b981" : "#0284c7",
        fillOpacity: 0.95,
      })
        .bindPopup(`<strong>${st.name}</strong><br/><span style="font-size:11px;opacity:0.8">${st.nameBn}</span>`)
        .addTo(map);
    });

    mapRef.current = map;

    return () => {
      map.remove();
      mapRef.current = null;
      tileLayerRef.current = null;
      busMarkersRef.current = {};
      userMarkerRef.current = null;
    };
  }, [showMap]);

  // Swap street / satellite tiles cleanly
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;
    if (tileLayerRef.current) {
      map.removeLayer(tileLayerRef.current);
    }
    const url =
      mapStyle === "satellite"
        ? "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
        : "https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png";
    tileLayerRef.current = L.tileLayer(url, { maxZoom: 19 }).addTo(map);
  }, [mapStyle, showMap]);

  // Keep Leaflet size synced when switching tabs on mobile
  useEffect(() => {
    if (showMap && mapRef.current) {
      setTimeout(() => mapRef.current?.invalidateSize(), 120);
    }
  }, [showMap]);

  // Sync bus markers on map
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;

    fleet.forEach((bus) => {
      const isSelected = bus.id === selectedBusId;
      const icon = L.divIcon({
        className: "cm-bus-marker-wrap",
        iconSize: [0, 0],
        html: `
          <div class="cm-bus-pin">
            <div class="cm-bus-pin-bubble" style="background:${bus.color};${isSelected ? "box-shadow:0 0 0 4px rgba(56,189,248,0.55),0 6px 18px rgba(0,0,0,0.5);" : ""}">
              🚌
            </div>
            <div class="cm-bus-pin-label">${bus.nameEn}${bus.isDriving ? ` · ${bus.speed} km/h` : ""}</div>
          </div>
        `,
      });

      const existing = busMarkersRef.current[bus.id];
      if (existing) {
        existing.setLatLng([bus.lat, bus.lon]);
        existing.setIcon(icon);
        existing.setZIndexOffset(isSelected ? 1000 : bus.isDriving ? 500 : 100);
      } else {
        const marker = L.marker([bus.lat, bus.lon], { icon })
          .on("click", () => {
            hapticTick();
            setSelectedBusId(bus.id);
          })
          .addTo(map);
        busMarkersRef.current[bus.id] = marker;
      }
    });
  }, [fleet, selectedBusId, showMap]);

  // Center map when user explicitly selects a bus
  const focusBusOnMap = useCallback((bus: MbstuBusData) => {
    hapticTick();
    setSelectedBusId(bus.id);
    if (!isDesktop) setViewMode("map");
    setTimeout(() => {
      mapRef.current?.flyTo([bus.lat, bus.lon], 16, { duration: 0.65 });
    }, 100);
  }, [isDesktop]);

  const handleRecenterCampus = () => {
    hapticTick();
    mapRef.current?.flyTo(CAMPUS_CENTER, 15, { duration: 0.6 });
  };

  const handleLocateUser = () => {
    hapticTick();
    const bridge = nativeBridge();
    if (bridge?.hasLocationPermission && !bridge.hasLocationPermission()) {
      bridge.requestLocationPermission?.();
      return;
    }
    if (!navigator.geolocation) return;
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const coords: [number, number] = [pos.coords.latitude, pos.coords.longitude];
        setUserPos(coords);
        if (mapRef.current) {
          if (userMarkerRef.current) {
            userMarkerRef.current.setLatLng(coords);
          } else {
            userMarkerRef.current = L.circleMarker(coords, {
              radius: 7,
              color: "#ffffff",
              weight: 2,
              fillColor: "#3b82f6",
              fillOpacity: 1,
            }).addTo(mapRef.current);
          }
          mapRef.current.flyTo(coords, 16, { duration: 0.6 });
        }
      },
      () => {},
      { enableHighAccuracy: true, timeout: 8000 }
    );
  };

  const handleCallPilot = (phone?: string) => {
    if (!phone) return;
    hapticTick();
    const bridge = nativeBridge();
    if (bridge?.dialDriver) {
      bridge.dialDriver(phone);
    } else {
      window.location.href = `tel:${phone}`;
    }
  };

  const toggleBusAlert = (busId: string) => {
    hapticTick();
    const next = !(alertMap[busId] ?? false);
    setAlertMap((prev) => ({ ...prev, [busId]: next }));
    try {
      nativeBridge()?.setAlarmForBusDeparture?.(busId, next);
    } catch {}
  };

  const statusTone = isDemoMode
    ? "demo"
    : wsStatus === "connected" && movingCount > 0
    ? "live"
    : wsStatus === "disconnected"
    ? "offline"
    : "waiting";

  const statusLabel = isDemoMode
    ? "Demo"
    : wsStatus === "connected" && movingCount > 0
    ? `${movingCount} Live`
    : wsStatus === "connected"
    ? "Connected"
    : wsStatus === "disconnected"
    ? "Reconnecting"
    : "Connecting";

  return (
    <div className="cm-transit-root">
      {/* Top Bar */}
      <header className="cm-transit-topbar">
        <div className="cm-transit-brand">
          <div className="cm-transit-brand-icon">
            <Bus size={18} />
          </div>
          <div className="cm-transit-brand-text">
            <div className="cm-transit-title-row">
              <span className="cm-transit-title">MBSTU Transit</span>
              <span className={`cm-status-pill ${statusTone}`}>
                <span className="cm-pulse-dot" />
                {statusLabel}
              </span>
            </div>
            <span className="cm-transit-subtitle">
              {userPos ? "GPS Active · " : ""}28 Corridor Stops · Tangail ⇄ Campus
            </span>
          </div>
        </div>

        <div className="cm-topbar-actions">
          {!isDesktop && (
            <div className="cm-segmented" role="tablist">
              <button
                type="button"
                className={`cm-seg-btn ${viewMode === "list" ? "active" : ""}`}
                onClick={() => {
                  hapticTick();
                  setViewMode("list");
                }}
              >
                <List size={14} />
                <span>Fleet</span>
              </button>
              <button
                type="button"
                className={`cm-seg-btn ${viewMode === "map" ? "active" : ""}`}
                onClick={() => {
                  hapticTick();
                  setViewMode("map");
                }}
              >
                <MapIcon size={14} />
                <span>Map</span>
              </button>
            </div>
          )}
        </div>
      </header>

      {/* Main Split / Tabbed Body */}
      <div className="cm-transit-body">
        {showList && (
          <aside className="cm-fleet-pane">
            <div className="cm-fleet-controls">
              <div className="cm-stats-row">
                <div className="cm-stat-card">
                  <span className="cm-stat-value" style={{ color: "#34d399" }}>{movingCount}</span>
                  <span className="cm-stat-label">Active Now</span>
                </div>
                <div className="cm-stat-card">
                  <span className="cm-stat-value">{fleet.length}</span>
                  <span className="cm-stat-label">Total Buses</span>
                </div>
                <div className="cm-stat-card">
                  <span className="cm-stat-value" style={{ color: "#38bdf8" }}>{CORRIDOR_STATIONS.length}</span>
                  <span className="cm-stat-label">Route Stops</span>
                </div>
              </div>

              <div className="cm-search-wrap">
                <Search size={15} className="cm-search-icon" />
                <input
                  type="text"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Search bus name, code (SB0002), or route…"
                  className="cm-search-input"
                />
                {searchQuery && (
                  <button
                    type="button"
                    className="cm-search-clear"
                    onClick={() => setSearchQuery("")}
                    aria-label="Clear search"
                  >
                    <X size={14} />
                  </button>
                )}
              </div>

              <div className="cm-filter-row">
                <button
                  type="button"
                  className={`cm-filter-chip ${filterMode === "all" ? "active" : ""}`}
                  onClick={() => setFilterMode("all")}
                >
                  All ({fleet.length})
                </button>
                <button
                  type="button"
                  className={`cm-filter-chip ${filterMode === "moving" ? "active" : ""}`}
                  onClick={() => setFilterMode("moving")}
                >
                  Moving ({movingCount})
                </button>
                <button
                  type="button"
                  className={`cm-filter-chip ${filterMode === "standby" ? "active" : ""}`}
                  onClick={() => setFilterMode("standby")}
                >
                  Standby
                </button>
                <button
                  type="button"
                  className={`cm-demo-chip ${isDemoMode ? "active" : ""}`}
                  onClick={() => {
                    hapticTick();
                    setIsDemoMode((v) => !v);
                  }}
                >
                  {isDemoMode ? <Square size={11} /> : <Play size={11} />}
                  <span>{isDemoMode ? "Stop Demo" : "Demo"}</span>
                </button>
              </div>
            </div>

            <div className="cm-bus-list">
              {filteredFleet.length === 0 ? (
                <div className="cm-empty-state">
                  <Bus size={28} />
                  <div style={{ fontWeight: 700, color: "#e2e8f0" }}>No matching buses</div>
                  <div style={{ fontSize: 12 }}>Try clearing your search or filter.</div>
                </div>
              ) : (
                filteredFleet.map((bus) => {
                  const sched = activeSchedules[bus.id];
                  const nearest = findNearestStop(bus.lat, bus.lon);
                  return (
                    <div
                      key={bus.id}
                      className={`cm-bus-card ${selectedBusId === bus.id ? "selected" : ""}`}
                      onClick={() => focusBusOnMap(bus)}
                    >
                      <div className="cm-bus-card-top">
                        <div className="cm-bus-id-group">
                          <div className="cm-bus-badge" style={{ background: bus.color }}>
                            {bus.id.replace("SB", "")}
                          </div>
                          <div className="cm-bus-names">
                            <div className="cm-bus-name-row">
                              <span className="cm-bus-name">{bus.nameEn} ({bus.nameBn})</span>
                              <span className="cm-bus-code">{bus.id}</span>
                            </div>
                            <span className="cm-bus-route">{bus.routeName}</span>
                          </div>
                        </div>

                        <span className={`cm-drive-badge ${bus.isDriving ? "moving" : "standby"}`}>
                          {bus.isDriving ? `${bus.speed} km/h` : "Standby"}
                        </span>
                      </div>

                      <div className="cm-bus-meta-grid">
                        <div className="cm-meta-box">
                          <span className="cm-meta-label">Next From Campus</span>
                          <span className="cm-meta-val">{sched?.fromCampus || "--:--"}</span>
                        </div>
                        <div className="cm-meta-box">
                          <span className="cm-meta-label">Next To Campus</span>
                          <span className="cm-meta-val">{sched?.toCampus || "--:--"}</span>
                        </div>
                      </div>

                      <div className="cm-bus-card-footer">
                        <span className="cm-next-stop-text">
                          <MapPin size={13} color="#38bdf8" />
                          <span>
                            Near {nearest.station.name} ({nearest.distanceM}m)
                          </span>
                        </span>
                        <div className="cm-card-actions">
                          {sched?.pilotContact && (
                            <button
                              type="button"
                              className="cm-btn-ghost"
                              onClick={(e) => {
                                e.stopPropagation();
                                handleCallPilot(sched.pilotContact);
                              }}
                            >
                              <PhoneCall size={12} />
                              <span>Call</span>
                            </button>
                          )}
                          <button
                            type="button"
                            className="cm-btn-primary"
                            onClick={(e) => {
                              e.stopPropagation();
                              focusBusOnMap(bus);
                            }}
                          >
                            <Navigation size={12} />
                            <span>Track</span>
                          </button>
                        </div>
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          </aside>
        )}

        {showMap && (
          <section className="cm-map-pane">
            <div ref={mapContainerRef} className="cm-leaflet-host" />

            {/* Quick Bus Selector Strip */}
            <div className="cm-map-bus-strip">
              {fleet.map((bus) => (
                <button
                  key={bus.id}
                  type="button"
                  className={`cm-map-bus-chip ${selectedBusId === bus.id ? "active" : ""}`}
                  onClick={() => focusBusOnMap(bus)}
                >
                  <span className="cm-map-chip-dot" style={{ background: bus.isDriving ? "#34d399" : bus.color }} />
                  <span>{bus.nameEn}</span>
                </button>
              ))}
            </div>

            {/* Map Utility FABs */}
            <div className="cm-map-controls">
              <button
                type="button"
                className={`cm-map-fab ${mapStyle === "satellite" ? "active" : ""}`}
                onClick={() => {
                  hapticTick();
                  setMapStyle((s) => (s === "street" ? "satellite" : "street"));
                }}
                title="Toggle Street / Satellite"
              >
                <Layers size={18} />
              </button>
              <button
                type="button"
                className="cm-map-fab"
                onClick={handleRecenterCampus}
                title="Center on Campus"
              >
                <Compass size={18} />
              </button>
              <button
                type="button"
                className={`cm-map-fab ${userPos ? "active" : ""}`}
                onClick={handleLocateUser}
                title="My Location"
              >
                <LocateFixed size={18} />
              </button>
              <button
                type="button"
                className={`cm-map-fab ${isDemoMode ? "active" : ""}`}
                onClick={() => {
                  hapticTick();
                  setIsDemoMode((v) => !v);
                }}
                title="Toggle Live Demo"
              >
                {isDemoMode ? <Square size={16} /> : <Play size={16} />}
              </button>
            </div>

            {/* Selected Bus Bottom Detail Sheet */}
            {selectedBus && (
              <div className="cm-detail-sheet">
                <div className="cm-detail-header">
                  <div className="cm-bus-id-group">
                    <div className="cm-bus-badge" style={{ background: selectedBus.color }}>
                      {selectedBus.id.replace("SB", "")}
                    </div>
                    <div className="cm-bus-names">
                      <div className="cm-bus-name-row">
                        <span className="cm-bus-name">
                          {selectedBus.nameEn} ({selectedBus.nameBn})
                        </span>
                        <span className="cm-bus-code">{selectedBus.id}</span>
                      </div>
                      <span className="cm-bus-route">{selectedBus.routeName}</span>
                    </div>
                  </div>
                  <button
                    type="button"
                    className="cm-btn-ghost"
                    onClick={() => setSelectedBusId(null)}
                    aria-label="Close bus details"
                  >
                    <X size={15} />
                  </button>
                </div>

                {(() => {
                  const sched = activeSchedules[selectedBus.id];
                  const nearest = findNearestStop(selectedBus.lat, selectedBus.lon);
                  const alertEnabled = alertMap[selectedBus.id] ?? false;
                  return (
                    <>
                      <div className="cm-detail-stats">
                        <div className="cm-meta-box">
                          <span className="cm-meta-label">Speed</span>
                          <span className="cm-meta-val" style={{ color: selectedBus.isDriving ? "#34d399" : "#94a3b8" }}>
                            {selectedBus.isDriving ? `${selectedBus.speed} km/h` : "Standby"}
                          </span>
                        </div>
                        <div className="cm-meta-box">
                          <span className="cm-meta-label">Nearest Stop</span>
                          <span className="cm-meta-val">{nearest.station.name}</span>
                        </div>
                        <div className="cm-meta-box">
                          <span className="cm-meta-label">Distance</span>
                          <span className="cm-meta-val">{nearest.distanceM} m</span>
                        </div>
                      </div>

                      {sched && (
                        <div className="cm-schedule-section">
                          {sched.campusToDistrict && sched.campusToDistrict.length > 0 && (
                            <div>
                              <div className="cm-schedule-group-title">
                                <Clock size={11} style={{ verticalAlign: "-1px", marginRight: 4 }} />
                                Campus → Tangail
                              </div>
                              <div className="cm-time-chips" style={{ marginTop: 5 }}>
                                {sched.campusToDistrict.map((t) => (
                                  <span key={t} className={`cm-time-chip ${t === sched.fromCampus ? "next" : ""}`}>
                                    {t}
                                  </span>
                                ))}
                              </div>
                            </div>
                          )}

                          {sched.districtToCampus && sched.districtToCampus.length > 0 && (
                            <div>
                              <div className="cm-schedule-group-title">Tangail → Campus</div>
                              <div className="cm-time-chips" style={{ marginTop: 5 }}>
                                {sched.districtToCampus.map((t) => (
                                  <span key={t} className={`cm-time-chip ${t === sched.toCampus ? "next" : ""}`}>
                                    {t}
                                  </span>
                                ))}
                              </div>
                            </div>
                          )}
                        </div>
                      )}

                      <div className="cm-bus-card-footer">
                        <button
                          type="button"
                          className="cm-btn-ghost"
                          onClick={() => toggleBusAlert(selectedBus.id)}
                        >
                          {alertEnabled ? <Bell size={13} color="#38bdf8" /> : <BellOff size={13} />}
                          <span>{alertEnabled ? "Alert On" : "Notify Departure"}</span>
                        </button>
                        <div className="cm-card-actions">
                          {sched?.pilotContact && (
                            <button
                              type="button"
                              className="cm-btn-primary"
                              onClick={() => handleCallPilot(sched.pilotContact)}
                            >
                              <PhoneCall size={13} />
                              <span>Call Pilot</span>
                            </button>
                          )}
                        </div>
                      </div>
                    </>
                  );
                })()}
              </div>
            )}
          </section>
        )}
      </div>
    </div>
  );
}
