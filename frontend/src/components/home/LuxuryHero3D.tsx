import React, { useMemo, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { Plane, MapPin, Calendar, Search, ShieldCheck, CheckCircle2, Compass } from 'lucide-react';
import { Tour } from '../../types/tour';
import { tourScheduleService, formatScheduleDate, computeScheduleStatus } from '../../services/tourScheduleService';

interface LuxuryHero3DProps {
  tours: Tour[];
  scheduleVersion?: number;
  searchTab: 'DOMESTIC' | 'INTERNATIONAL';
  setSearchTab: (tab: 'DOMESTIC' | 'INTERNATIONAL') => void;
  departure: string;
  setDeparture: (val: string) => void;
  selectedTourId: string;
  setSelectedTourId: (val: string) => void;
  departDate: string;
  setDepartDate: (val: string) => void;
  onSearchSubmit: (e: React.FormEvent) => void;
}

const normalizeLocationLabel = (raw?: string): string => {
  if (!raw) return '';
  return raw
    .trim()
    .replace(/\s+/g, ' ')
    .replace(/^TP\.\s*Hồ Chí Minh$/i, 'TP. Hồ Chí Minh');
};

const normalizeLocationKey = (raw?: string): string =>
  normalizeLocationLabel(raw).toLowerCase().replace(/\s+/g, '');

export const LuxuryHero3D: React.FC<LuxuryHero3DProps> = ({
  tours,
  scheduleVersion = 0,
  searchTab,
  setSearchTab,
  departure,
  setDeparture,
  selectedTourId,
  setSelectedTourId,
  departDate,
  setDepartDate,
  onSearchSubmit,
}) => {
  const navigate = useNavigate();

  // 1. Lọc toàn bộ tour theo loại hành trình (Trong nước / Ngoài nước)
  const categoryTours = useMemo(() => {
    const byCategory = tours.filter((t) =>
      searchTab === 'INTERNATIONAL' ? t.category === 'NUOC_NGOAI' : t.category !== 'NUOC_NGOAI'
    );
    // Ưu tiên chỉ hiện tour đang có lịch khởi hành sắp tới nếu dữ liệu lịch đã tải xong
    const withUpcoming = byCategory.filter((t) => tourScheduleService.hasUpcomingSchedule(t.id));
    return withUpcoming.length > 0 ? withUpcoming : byCategory;
  }, [tours, searchTab, scheduleVersion]);

  // 2. Danh sách Điểm khởi hành động theo Loại hành trình đang chọn
  const departureOptions = useMemo(() => {
    const map = new Map<string, string>();
    categoryTours.forEach((t) => {
      const label = normalizeLocationLabel(t.departureLocation);
      if (!label) return;
      const key = normalizeLocationKey(label);
      if (!map.has(key)) {
        map.set(key, label);
      }
    });
    return Array.from(map.values()).sort((a, b) => a.localeCompare(b, 'vi'));
  }, [categoryTours]);

  // 3. Danh sách Tour động theo Loại hành trình + Điểm khởi hành (nếu có chọn)
  const tourOptions = useMemo(() => {
    if (!departure) return categoryTours;
    const depKey = normalizeLocationKey(departure);
    return categoryTours.filter((t) => normalizeLocationKey(t.departureLocation) === depKey);
  }, [categoryTours, departure]);

  // 4. Danh sách Ngày khởi hành sắp tới (lấy theo Tour đang chọn, hoặc toàn bộ tour trong nhóm)
  const dateOptions = useMemo(() => {
    const sourceTours = selectedTourId
      ? tourOptions.filter((t) => String(t.id) === selectedTourId)
      : tourOptions;

    const dateMap = new Map<string, { rawDate: string; label: string; tourCount: number; seats?: number }>();

    sourceTours.forEach((t) => {
      const visaConfig = {
        requiresVisa: t.requiresVisa,
        visaProcessingDays: t.visaProcessingDays,
        visaBufferDays: t.visaBufferDays,
      };
      const upcoming = tourScheduleService.getUpcomingSchedulesForUser(t.id, t.category, visaConfig);
      upcoming.forEach((s) => {
        const computed = computeScheduleStatus(s, t.category, visaConfig);
        if (!computed.isBookable) return;
        const raw = s.startDate;
        const formatted = formatScheduleDate(raw);
        const seats = Math.max(0, s.maxParticipants - s.bookedCount);
        const existing = dateMap.get(raw);
        if (!existing) {
          dateMap.set(raw, {
            rawDate: raw,
            label: formatted,
            tourCount: 1,
            seats: selectedTourId ? seats : undefined,
          });
        } else {
          existing.tourCount += 1;
        }
      });
    });

    return Array.from(dateMap.values()).sort((a, b) => a.rawDate.localeCompare(b.rawDate));
  }, [tourOptions, selectedTourId, scheduleVersion]);

  // Tự động đồng bộ xóa chọn cũ nếu đổi Loại hành trình / Điểm khởi hành / Tour làm lựa chọn trước không còn hợp lệ
  useEffect(() => {
    if (departure && !departureOptions.some((opt) => normalizeLocationKey(opt) === normalizeLocationKey(departure))) {
      setDeparture('');
    }
  }, [departure, departureOptions, setDeparture]);

  useEffect(() => {
    if (selectedTourId && !tourOptions.some((t) => String(t.id) === selectedTourId)) {
      setSelectedTourId('');
    }
  }, [selectedTourId, tourOptions, setSelectedTourId]);

  useEffect(() => {
    if (departDate && !dateOptions.some((d) => d.rawDate === departDate)) {
      setDepartDate('');
    }
  }, [departDate, dateOptions, setDepartDate]);

  const handleTabChange = (nextTab: 'DOMESTIC' | 'INTERNATIONAL') => {
    setSearchTab(nextTab);
    setDeparture('');
    setSelectedTourId('');
    setDepartDate('');
  };

  return (
    <section className="relative bg-[#0B3B49] text-white overflow-hidden">
      {/* Subtle Architectural Ocean Glow */}
      <div className="absolute -top-24 -right-24 w-[480px] h-[480px] rounded-full bg-[#0D9488]/20 blur-[110px] pointer-events-none" />
      <div className="absolute bottom-0 left-1/4 w-[380px] h-[220px] rounded-full bg-[#D95D39]/10 blur-[100px] pointer-events-none" />

      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-10 pb-12 relative z-10 space-y-8">
        {/* Top Row: Editorial Copy + Live Boarding Pass & Visa Preview */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-center">
          {/* Left Copy */}
          <div className="lg:col-span-7 space-y-4">
            <div className="inline-flex flex-wrap items-center gap-2 px-3.5 py-1.5 rounded-lg bg-[#134E5E] border border-[#5EEAD4]/25 text-[#5EEAD4] text-[11px] font-extrabold uppercase tracking-wider">
              <span>Trọn gói vé máy bay đoàn</span>
              <span className="opacity-50">·</span>
              <span>Ủy quyền hồ sơ Visa</span>
              <span className="opacity-50">·</span>
              <span>Đặt cọc 30% VietQR</span>
            </div>

            <h1 className="font-display text-3xl sm:text-4xl lg:text-[42px] font-black leading-[1.15] tracking-tight text-white">
              Bay trọn gói theo đoàn, <br className="hidden sm:inline" />
              lo luôn hồ sơ Visa
            </h1>

            <p className="text-sm sm:text-base text-slate-200/90 max-w-2xl leading-relaxed">
              Giá tour đã gồm vé máy bay khứ hồi &amp; 20–23kg hành lý ký gửi. Trưởng đoàn đón làm thủ tục tại sân bay, giữ chỗ chỉ với 30%.
            </p>
          </div>

          {/* Right Live Boarding Pass Preview */}
          <div className="lg:col-span-5 relative">
            <div className="rounded-2xl overflow-hidden border border-white/15 shadow-2xl relative h-48 sm:h-52">
              <img
                src="/images/tours/phuong-hoang-co-tran-truong-gia-gioi/01.jpg"
                alt="Hành trình du lịch trọn gói SmartTravel"
                className="w-full h-full object-cover"
              />
              <div className="absolute inset-0 bg-gradient-to-t from-[#0B3B49]/75 via-[#0B3B49]/10 to-transparent" />
            </div>

            {/* Floating Live Boarding Pass Card */}
            <div className="relative -mt-12 mx-2 sm:mx-3 rounded-xl bg-white text-[#0F172A] border-2 border-[#99F6E4] shadow-xl p-3.5 space-y-1.5">
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <div className="flex items-center gap-1.5 text-xs font-extrabold text-[#0B3B49]">
                  <Plane className="h-4 w-4 text-[#0D9488]" />
                  <span>VÉ ĐOÀN MẪU #BKX1B00C</span>
                </div>
                <span className="text-[11px] font-black text-[#0F5264] bg-[#E6F4F1] px-2 py-0.5 rounded-md">
                  SGN → ICN · Vietnam Airlines
                </span>
              </div>

              <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-semibold text-[#0D9488]">
                <span className="inline-flex items-center gap-1">
                  <CheckCircle2 className="h-3.5 w-3.5" /> Đã gồm 07kg xách tay + 23kg ký gửi
                </span>
                <span className="inline-flex items-center gap-1">
                  <ShieldCheck className="h-3.5 w-3.5" /> Đón tại Cột 10 Ga Quốc tế TSN
                </span>
              </div>

              <div className="text-[11px] font-bold text-[#D95D39]">
                • Đã cọc 30% VietQR · Tiến độ Visa: Đại lý hỗ trợ nộp ĐSQ Hàn Quốc
              </div>
            </div>
          </div>
        </div>

        {/* Bottom Row: Crisp White Cascading Quick Tour Search Box */}
        <form
          onSubmit={onSearchSubmit}
          className="bg-white rounded-2xl p-4 sm:p-5 shadow-float border border-[#E6E1DA] text-[#0F172A]"
        >
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-12 gap-3.5 items-end">
            {/* 1. Loại hành trình (Trong nước / Ngoài nước) */}
            <div className="lg:col-span-2 space-y-1.5">
              <label className="text-[11px] font-bold text-[#526071] uppercase tracking-wider flex items-center gap-1.5">
                <Plane className="h-3.5 w-3.5 text-[#0D9488]" /> Loại hành trình
              </label>
              <select
                value={searchTab}
                onChange={(e) => handleTabChange(e.target.value as 'DOMESTIC' | 'INTERNATIONAL')}
                className="w-full h-12 rounded-xl border border-[#CBD5E1] bg-[#F8FAFC] px-3 text-sm font-bold text-[#0B3B49] focus:border-[#0D9488] focus:bg-white focus:outline-none transition"
              >
                <option value="DOMESTIC">Tour Trong nước</option>
                <option value="INTERNATIONAL">Tour Ngoài nước</option>
              </select>
            </div>

            {/* 2. Điểm khởi hành (tự động lọc theo Trong nước / Ngoài nước) */}
            <div className="lg:col-span-2 space-y-1.5">
              <label className="text-[11px] font-bold text-[#526071] uppercase tracking-wider flex items-center gap-1.5">
                <MapPin className="h-3.5 w-3.5 text-[#0D9488]" /> Điểm khởi hành
              </label>
              <select
                value={departure}
                onChange={(e) => {
                  setDeparture(e.target.value);
                  setSelectedTourId('');
                  setDepartDate('');
                }}
                className="w-full h-12 rounded-xl border border-[#CBD5E1] bg-[#F8FAFC] px-3 text-sm font-semibold text-[#0F172A] focus:border-[#0D9488] focus:bg-white focus:outline-none transition"
              >
                <option value="">Tất cả điểm khởi hành</option>
                {departureOptions.map((loc) => (
                  <option key={loc} value={loc}>
                    {loc}
                  </option>
                ))}
              </select>
            </div>

            {/* 3. Chọn Tour (tự động liệt kê tất cả tour Trong nước / Ngoài nước) */}
            <div className="lg:col-span-3 space-y-1.5">
              <label className="text-[11px] font-bold text-[#526071] uppercase tracking-wider flex items-center gap-1.5">
                <Compass className="h-3.5 w-3.5 text-[#0D9488]" /> Chọn tour
              </label>
              <select
                value={selectedTourId}
                onChange={(e) => {
                  setSelectedTourId(e.target.value);
                  setDepartDate('');
                }}
                className="w-full h-12 rounded-xl border border-[#CBD5E1] bg-[#F8FAFC] px-3 text-sm font-semibold text-[#0F172A] focus:border-[#0D9488] focus:bg-white focus:outline-none transition"
              >
                <option value="">
                  {searchTab === 'INTERNATIONAL'
                    ? `Tất cả tour ngoài nước (${tourOptions.length})`
                    : `Tất cả tour trong nước (${tourOptions.length})`}
                </option>
                {tourOptions.map((t) => (
                  <option key={t.id} value={String(t.id)}>
                    {t.title} ({(t.price || 0).toLocaleString('vi-VN')}đ)
                  </option>
                ))}
              </select>
            </div>

            {/* 4. Ngày khởi hành (tự động liệt kê tất cả ngày sắp khởi hành còn nhận khách) */}
            <div className="lg:col-span-3 space-y-1.5">
              <label className="text-[11px] font-bold text-[#526071] uppercase tracking-wider flex items-center gap-1.5">
                <Calendar className="h-3.5 w-3.5 text-[#0D9488]" /> Ngày khởi hành
              </label>
              <select
                value={departDate}
                onChange={(e) => setDepartDate(e.target.value)}
                className="w-full h-12 rounded-xl border border-[#CBD5E1] bg-[#F8FAFC] px-3 text-sm font-semibold text-[#0F172A] focus:border-[#0D9488] focus:bg-white focus:outline-none transition"
              >
                <option value="">
                  {dateOptions.length > 0
                    ? `Tất cả ngày khởi hành (${dateOptions.length})`
                    : 'Chưa có lịch mở bán'}
                </option>
                {dateOptions.map((d) => (
                  <option key={d.rawDate} value={d.rawDate}>
                    {selectedTourId && d.seats !== undefined
                      ? `${d.label} (Còn ${d.seats} chỗ)`
                      : `${d.label} (${d.tourCount} tour)`}
                  </option>
                ))}
              </select>
            </div>

            {/* Coral CTA Button */}
            <div className="lg:col-span-2">
              <button
                type="submit"
                className="w-full h-12 rounded-xl bg-[#D95D39] hover:bg-[#C24E2D] active:scale-[0.99] text-white font-extrabold text-sm transition shadow-md flex items-center justify-center gap-2 cursor-pointer"
              >
                <Search className="h-4 w-4" />
                <span>{selectedTourId ? 'Xem tour ngay' : 'Tìm tour'}</span>
              </button>
            </div>
          </div>
        </form>

        {/* Quick Action Link */}
        <div className="flex flex-wrap items-center justify-between gap-3 text-xs text-slate-300">
          <div className="flex flex-wrap items-center gap-4">
            <span className="inline-flex items-center gap-1.5">
              <CheckCircle2 className="h-4 w-4 text-[#5EEAD4]" /> {tours.length || 19} Tour trọn gói đang mở bán
            </span>
            <span className="inline-flex items-center gap-1.5">
              <CheckCircle2 className="h-4 w-4 text-[#5EEAD4]" /> Tự động xuất Vé điện tử E-Ticket QR
            </span>
          </div>
          <button
            type="button"
            onClick={() => navigate('/tours')}
            className="text-[#5EEAD4] hover:text-white font-bold transition cursor-pointer"
          >
            Xem toàn bộ danh sách tour →
          </button>
        </div>
      </div>
    </section>
  );
};
