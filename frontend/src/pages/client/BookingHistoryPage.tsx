import React, { useState, useEffect, useMemo } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import { bookingService } from '../../services/bookingService';
import { Booking } from '../../types/booking';
import {
  History,
  Package,
  QrCode,
  XCircle,
  Star,
  Globe,
  Mail,
  Building2,
  FileText,
  Sparkles,
  Download,
  CreditCard,
  EyeOff,
  CheckCircle2,
  Clock,
  Ban,
} from 'lucide-react';
import useAuth from '../../hooks/useAuth';
import { useRefetchOnFocus } from '../../hooks/useRefetchOnFocus';
import { visaService } from '../../services/visaService';
import { MyVisaTracker } from '../../components/visa/MyVisaTracker';
import { VisaApplicationResponse, VisaRequirementResponse } from '../../types/visa';
import { PaymentQrModal } from '../../components/payment/PaymentQrModal';
import { paymentService } from '../../services/paymentService';

type HistoryTab = 'UPCOMING' | 'COMPLETED' | 'CANCELLED';

const UPCOMING_STATUSES = new Set(['PENDING', 'DEPOSITED', 'CONFIRMED', 'PAID', 'CHECKED_IN']);
const COMPLETED_STATUSES = new Set(['COMPLETED']);
const CANCELLED_STATUSES = new Set(['CANCELLED', 'REFUNDED']);

export const BookingHistoryPage: React.FC = () => {
  const navigate = useNavigate();
  const { user } = useAuth();

  const getStoredUser = () => {
    try {
      const saved = localStorage.getItem('user');
      return saved ? JSON.parse(saved) : null;
    } catch {
      return null;
    }
  };
  const activeUser = user || getStoredUser();
  const currentEmail = activeUser?.email || '';

  const [bookings, setBookings] = useState<Booking[]>([]);
  const [loading, setLoading] = useState(true);
  const [fetchError, setFetchError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<HistoryTab>('UPCOMING');
  const [selectedTicket, setSelectedTicket] = useState<Booking | null>(null);
  const [paymentBooking, setPaymentBooking] = useState<Booking | null>(null);
  const [remainingPaymentBooking, setRemainingPaymentBooking] = useState<Booking | null>(null);
  const [tourVendors, setTourVendors] = useState<Record<number, string>>({});
  const [tourRequiresVisa, setTourRequiresVisa] = useState<Record<number, boolean>>({});
  const [tourVisaLeadDays, setTourVisaLeadDays] = useState<Record<number, number>>({});

  // Action loading states
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [hidingId, setHidingId] = useState<number | null>(null);
  const [downloadingInvoice, setDownloadingInvoice] = useState<string | null>(null);
  const [resendingInvoice, setResendingInvoice] = useState<string | null>(null);
  const [sendingEmail, setSendingEmail] = useState(false);

  // Visa modal states
  const [selectedVisaBooking, setSelectedVisaBooking] = useState<Booking | null>(null);
  const [visaApp, setVisaApp] = useState<VisaApplicationResponse | null>(null);
  const [visaReqs, setVisaReqs] = useState<VisaRequirementResponse[]>([]);
  const [loadingVisa, setLoadingVisa] = useState(false);

  // P1-09: Tick mỗi giây để hiển thị đồng hồ giữ chỗ 3 phút cho các đơn PENDING
  const [nowTick, setNowTick] = useState<number>(() => Date.now());
  const [bookingsFetchedAtMs, setBookingsFetchedAtMs] = useState<number>(() => Date.now());
  const hasPendingBooking = useMemo(() => bookings.some((b) => b.status === 'PENDING'), [bookings]);

  useEffect(() => {
    if (!hasPendingBooking) return;
    const t = setInterval(() => setNowTick(Date.now()), 1000);
    return () => clearInterval(t);
  }, [hasPendingBooking]);

  const getPendingRemainingSeconds = (b: Booking): number => {
    if (b.holdExpiresAtEpochMs != null && Number.isFinite(b.holdExpiresAtEpochMs)) {
      return Math.max(0, Math.floor((b.holdExpiresAtEpochMs - nowTick) / 1000));
    }
    if (b.remainingHoldSeconds != null && Number.isFinite(b.remainingHoldSeconds)) {
      const elapsedSec = Math.max(0, Math.floor((nowTick - bookingsFetchedAtMs) / 1000));
      return Math.max(0, Math.floor(b.remainingHoldSeconds) - elapsedSec);
    }
    if (b.holdExpiresAt) {
      const exp = new Date(b.holdExpiresAt).getTime();
      if (!Number.isNaN(exp)) return Math.max(0, Math.floor((exp - nowTick) / 1000));
    }
    if (b.createdAt) {
      const created = new Date(b.createdAt).getTime();
      if (!Number.isNaN(created)) return Math.max(0, 180 - Math.floor((nowTick - created) / 1000));
    }
    return 0;
  };

  useEffect(() => {
    fetchBookings();
  }, [user]);

  useRefetchOnFocus(() => {
    void fetchBookings();
  }, 3000, !!user);

  useEffect(() => {
    if (bookings.length === 0) return;
    const fetchTourMeta = async () => {
      try {
        const { tourService } = await import('../../services/tourService');
        const uniqueIds = Array.from(new Set(bookings.map((b) => b.tourId).filter(Boolean)));
        const newVendorMap: Record<number, string> = {};
        const newVisaMap: Record<number, boolean> = {};
        const newLeadMap: Record<number, number> = {};
        await Promise.all(
          uniqueIds.map(async (id) => {
            try {
              const res = await tourService.getTourById(id);
              if (res?.data?.vendorName) {
                newVendorMap[id] = res.data.vendorName;
              }
              if (res?.data?.requiresVisa !== undefined) {
                newVisaMap[id] = Boolean(res.data.requiresVisa);
              }
              if (res?.data?.visaProcessingDays != null) {
                newLeadMap[id] = Number(res.data.visaProcessingDays) + Number(res.data.visaBufferDays ?? 3);
              }
            } catch {
              // ignore individual tour fetch error
            }
          })
        );
        setTourVendors((prev) => ({ ...prev, ...newVendorMap }));
        setTourRequiresVisa((prev) => ({ ...prev, ...newVisaMap }));
        setTourVisaLeadDays((prev) => ({ ...prev, ...newLeadMap }));
      } catch (e) {
        console.error('Lỗi lấy danh mục tour:', e);
      }
    };
    fetchTourMeta();
  }, [bookings]);

  const fetchBookings = async () => {
    setLoading(true);
    setFetchError(null);
    try {
      const res = await bookingService.getMyBookings();
      const serverList: Booking[] = res.success && Array.isArray(res.data) ? res.data : [];
      // Loại bỏ mọi đơn đã ẩn mềm phòng trường hợp dữ liệu cache
      const visibleList = serverList.filter((b) => !b.hiddenByCustomer);
      setBookingsFetchedAtMs(Date.now());
      setBookings(visibleList);
    } catch (err: any) {
      console.error('Lỗi tải lịch sử đặt tour:', err);
      setFetchError(err?.response?.data?.message || 'Không thể tải danh sách đơn đặt tour từ máy chủ.');
      setBookings([]);
    } finally {
      setLoading(false);
    }
  };

  const tabCounts = useMemo(() => {
    let upcoming = 0;
    let completed = 0;
    let cancelled = 0;
    for (const b of bookings) {
      if (UPCOMING_STATUSES.has(b.status)) upcoming++;
      else if (COMPLETED_STATUSES.has(b.status)) completed++;
      else if (CANCELLED_STATUSES.has(b.status)) cancelled++;
    }
    return { upcoming, completed, cancelled };
  }, [bookings]);

  const visibleBookings = useMemo(() => {
    return bookings.filter((b) => {
      if (activeTab === 'UPCOMING') return UPCOMING_STATUSES.has(b.status);
      if (activeTab === 'COMPLETED') return COMPLETED_STATUSES.has(b.status);
      return CANCELLED_STATUSES.has(b.status);
    });
  }, [bookings, activeTab]);

  const handleResendETicket = async (bookingCode: string, ticket?: Booking) => {
    const defaultEmail = ticket?.contactEmail || currentEmail;
    const inputEmail = window.prompt('Vui lòng xác nhận hoặc nhập địa chỉ email nhận Vé điện tử E-Ticket:', defaultEmail);
    if (!inputEmail || !inputEmail.trim()) return;
    const destEmail = inputEmail.trim();
    try {
      setSendingEmail(true);
      const res = await bookingService.resendETicket(bookingCode, destEmail);
      alert(
        res?.data ||
          res?.message ||
          `Đã gửi lại vé điện tử E-Ticket về hòm thư ${destEmail} thành công! Quý khách vui lòng kiểm tra hộp thư đến (Inbox) hoặc Thư rác (Spam).`
      );
    } catch (err: any) {
      console.error('Lỗi khi gửi lại E-Ticket:', err);
      const errMsg = err?.response?.data?.message || err?.message || 'Có lỗi xảy ra khi gửi email';
      alert(`Không thể gửi vé qua email: ${errMsg}`);
    } finally {
      setSendingEmail(false);
    }
  };

  const handleOpenVisaTracker = async (b: Booking) => {
    if (!b.visaOptIn) {
      alert('Đơn đặt tour này không đăng ký dịch vụ ủy quyền làm Visa (bạn đã chọn tự túc Visa).');
      return;
    }
    setSelectedVisaBooking(b);
    setLoadingVisa(true);
    try {
      const reqs = await visaService.getRequirements(b.tourId);
      setVisaReqs(reqs || []);
      if (reqs && reqs.length > 0) {
        try {
          const app = await visaService.getApplication(b.id);
          setVisaApp(app);
        } catch {
          setVisaApp(null);
        }
      } else {
        setVisaApp(null);
      }
    } catch (e) {
      console.log('Error opening visa tracker', e);
      setVisaApp(null);
      setVisaReqs([]);
    } finally {
      setLoadingVisa(false);
    }
  };

  const handleCancelBooking = async (booking: Booking) => {
    if (cancellingId === booking.id) return;

    const confirmMessage =
      booking.status === 'PENDING'
        ? 'Bạn có chắc chắn muốn hủy đơn chờ thanh toán này? Chỗ ngồi giữ tạm sẽ được hoàn trả lại cho tour.'
        : 'Đơn này đã được thanh toán/đặt cọc. Khi hủy tour, khoản tiền đã thanh toán sẽ được đối soát theo chính sách hủy tour (tiền cọc có thể không được hoàn lại). Bạn có chắc chắn muốn hủy không?';

    if (!window.confirm(confirmMessage)) return;

    try {
      setCancellingId(booking.id);
      const res = await bookingService.cancelBooking(booking.id);
      if (res.success) {
        alert('Hủy đơn đặt tour thành công! Email xác nhận hủy đơn đã được gửi về hòm thư của bạn.');
        await fetchBookings();
        setActiveTab('CANCELLED');
      }
    } catch (err: any) {
      alert(err?.response?.data?.message || 'Không thể hủy đơn đặt tour. Vui lòng thử lại.');
    } finally {
      setCancellingId(null);
    }
  };

  const handleHideBooking = async (booking: Booking) => {
    if (hidingId === booking.id) return;
    if (
      !window.confirm(
        `Ẩn đơn hàng ${booking.bookingCode} khỏi lịch sử cá nhân của bạn? Dữ liệu giao dịch vẫn được lưu trữ trên hệ thống để phục vụ đối soát.`
      )
    ) {
      return;
    }
    try {
      setHidingId(booking.id);
      const res = await bookingService.hideBooking(booking.id);
      if (res.success) {
        await fetchBookings();
      }
    } catch (err: any) {
      alert(err?.response?.data?.message || 'Không thể ẩn đơn hàng lúc này.');
    } finally {
      setHidingId(null);
    }
  };

  const handleDownloadInvoice = async (booking: Booking) => {
    try {
      setDownloadingInvoice(booking.bookingCode);
      const blob = await paymentService.downloadInvoicePdf(booking.bookingCode);
      const url = window.URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      const isCancelledOrRefunded = booking.status === 'CANCELLED' || booking.status === 'REFUNDED';
      const isDep = booking.status === 'DEPOSITED' || (booking.isDeposit && !isCancelledOrRefunded);
      a.download = isCancelledOrRefunded
        ? `Hoa-Don-Da-Huy-${booking.bookingCode}.pdf`
        : isDep
        ? `Hoa-Don-Dat-Coc-30-${booking.bookingCode}.pdf`
        : `Hoa-Don-Dien-Tu-${booking.bookingCode}.pdf`;
      document.body.appendChild(a);
      a.click();
      window.URL.revokeObjectURL(url);
      document.body.removeChild(a);
    } catch (err: any) {
      alert(err?.response?.data?.message || 'Không thể tải hóa đơn điện tử lúc này.');
    } finally {
      setDownloadingInvoice(null);
    }
  };

  const handleResendInvoice = async (bookingCode: string, ticket?: Booking) => {
    const defaultEmail = ticket?.contactEmail || currentEmail;
    const inputEmail = window.prompt('Vui lòng xác nhận hoặc nhập địa chỉ email nhận Hóa đơn điện tử PDF:', defaultEmail);
    if (!inputEmail || !inputEmail.trim()) return;
    const destEmail = inputEmail.trim();
    try {
      setResendingInvoice(bookingCode);
      const res = await paymentService.resendInvoiceEmail(bookingCode, destEmail);
      alert(
        res?.data ||
          res?.message ||
          `Hóa đơn điện tử PDF đã được gửi tới email ${destEmail} thành công! Quý khách vui lòng kiểm tra hộp thư đến (Inbox) hoặc Thư rác (Spam).`
      );
    } catch (err: any) {
      console.error('Lỗi khi gửi lại hóa đơn:', err);
      alert(err?.response?.data?.message || 'Không thể gửi lại hóa đơn lúc này.');
    } finally {
      setResendingInvoice(null);
    }
  };

  const handlePaymentSuccess = async (booking: Booking) => {
    await fetchBookings();
    const isDep = booking.isDeposit || booking.status === 'DEPOSITED';
    setTimeout(() => {
      setSelectedTicket({ ...booking, status: isDep ? 'DEPOSITED' : 'PAID' });
    }, 400);
  };

  const handleRemainingPaymentSuccess = async (booking: Booking) => {
    alert(
      'Tất toán 70% còn lại thành công! Hóa đơn điện tử VAT 100% và Vé điện tử chính thức đã được xuất và gửi tới email của bạn.'
    );
    await fetchBookings();
    setTimeout(() => {
      setSelectedTicket({ ...booking, status: 'PAID', isDeposit: false, remainingAmount: 0 });
    }, 400);
  };

  const statusBadges: Record<string, { label: string; style: string }> = {
    DEPOSITED: { label: 'Đã Cọc 30%', style: 'bg-amber-50 text-amber-800 border-amber-300' },
    PAID: { label: 'Đã Thanh Toán Full', style: 'bg-emerald-50 text-emerald-800 border-emerald-300' },
    CONFIRMED: { label: 'Đã Xác Nhận', style: 'bg-emerald-50 text-emerald-800 border-emerald-300' },
    CHECKED_IN: { label: 'Đã Check-in (Đang đi tour)', style: 'bg-cyan-50 text-cyan-800 border-cyan-300' },
    COMPLETED: { label: 'Hoàn Thành Tour', style: 'bg-sky-50 text-sky-800 border-sky-300' },
    CANCELLED: { label: 'Đã Hủy Đơn', style: 'bg-rose-50 text-rose-800 border-rose-300' },
    REFUNDED: { label: 'Đã Hoàn Tiền', style: 'bg-purple-50 text-purple-800 border-purple-300' },
    PENDING: { label: 'Chờ Thanh Toán', style: 'bg-slate-100 text-slate-700 border-slate-300' },
  };

  return (
    <div className="min-h-screen bg-[#FAF8F5] text-[#0F172A] py-12 px-4 sm:px-6 lg:px-8 relative overflow-hidden font-sans">
      <div className="relative z-10 max-w-5xl mx-auto space-y-6">
        {/* Header */}
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl sm:text-3xl font-black text-[#0F172A] flex items-center gap-3 tracking-tight">
              <span className="p-2 rounded-xl bg-cyan-500/10 border border-cyan-500/20 text-[#0D9488] shadow-[0_0_12px_rgba(34,211,238,0.2)] shrink-0">
                <History className="h-6 w-6 sm:h-7 sm:w-7" />
              </span>
              Quản Lý Đơn Đặt Tour & Vé Điện Tử
            </h1>
            <p className="text-xs sm:text-sm text-[#526071] mt-2">
              Theo dõi trạng thái đơn hàng, xuất trình vé QR Code điện tử và lưu trữ nhật ký trải nghiệm du lịch.
            </p>
          </div>
        </div>

        {/* 3-Tab Navigation: Sắp đi / Đã hoàn thành / Đã hủy */}
        <div className="flex flex-wrap items-center gap-2 bg-white p-2 rounded-2xl border border-[#E6E1DA] shadow-sm">
          {[
            {
              id: 'UPCOMING' as HistoryTab,
              label: 'Sắp đi',
              count: tabCounts.upcoming,
              icon: Clock,
              activeCls: 'bg-[#0B3B49] text-white shadow-sm',
            },
            {
              id: 'COMPLETED' as HistoryTab,
              label: 'Đã hoàn thành',
              count: tabCounts.completed,
              icon: CheckCircle2,
              activeCls: 'bg-emerald-600 text-white shadow-sm',
            },
            {
              id: 'CANCELLED' as HistoryTab,
              label: 'Đã hủy',
              count: tabCounts.cancelled,
              icon: Ban,
              activeCls: 'bg-rose-600 text-white shadow-sm',
            },
          ].map((tab) => {
            const Icon = tab.icon;
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className={`flex-1 min-w-[130px] flex items-center justify-center gap-2 px-4 py-2.5 rounded-xl text-xs sm:text-sm font-bold transition cursor-pointer ${
                  isActive ? tab.activeCls : 'text-[#526071] hover:bg-[#FAF8F5] hover:text-[#0F172A]'
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" />
                <span>{tab.label}</span>
                <span
                  className={`px-2 py-0.5 rounded-full text-[11px] font-black ${
                    isActive ? 'bg-white/20 text-white' : 'bg-[#F4F1EC] text-[#475569]'
                  }`}
                >
                  {tab.count}
                </span>
              </button>
            );
          })}
        </div>

        {fetchError && (
          <div className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-semibold text-rose-700">
            {fetchError}
          </div>
        )}

        {loading ? (
          <div className="flex h-64 items-center justify-center bg-white rounded-3xl border border-[#E6E1DA]">
            <div className="h-10 w-10 animate-spin rounded-full border-4 border-sky-400 border-t-transparent shadow-[0_0_15px_rgba(56,189,248,0.4)]"></div>
          </div>
        ) : visibleBookings.length === 0 ? (
          <div className="rounded-3xl border border-dashed border-[#CBD5E1] p-16 text-center bg-white text-[#526071] space-y-4">
            <Package className="mx-auto h-12 w-12 text-slate-400" />
            <div className="text-base font-bold text-[#0F172A]">
              {activeTab === 'UPCOMING'
                ? 'Bạn chưa có chuyến đi nào sắp khởi hành'
                : activeTab === 'COMPLETED'
                ? 'Bạn chưa có hành trình nào đã hoàn thành'
                : 'Bạn chưa có đơn đặt tour nào đã hủy'}
            </div>
            <p className="text-xs text-[#526071] max-w-sm mx-auto">
              {activeTab === 'UPCOMING'
                ? 'Khám phá ngay hàng trăm tour du lịch hấp dẫn trong và ngoài nước cùng Smart Travel.'
                : 'Các đơn hàng thuộc nhóm này sẽ hiển thị tại đây để bạn dễ dàng tra cứu và đối soát.'}
            </p>
          </div>
        ) : (
          <div className="space-y-6">
            {visibleBookings.map((b) => {
              const badge = statusBadges[b.status] || {
                label: b.status,
                style: 'bg-slate-100 text-slate-700 border-slate-300',
              };
              const tourNeedsVisa =
                b.requiresVisa !== undefined ? Boolean(b.requiresVisa) : Boolean(tourRequiresVisa[b.tourId]);
              const isVisaOptedIn = Boolean(b.visaOptIn);
              const isCancelledOrRefunded = b.status === 'CANCELLED' || b.status === 'REFUNDED';
              const canCancel = ['PENDING', 'DEPOSITED', 'CONFIRMED', 'PAID'].includes(b.status);
              const canSoftHide = ['COMPLETED', 'CANCELLED', 'REFUNDED'].includes(b.status);

              const effectivePaid = Number(b.paidAmount ?? 0);
              const effectiveRefunded = Number(b.refundedAmount ?? 0);
              const retainedFee = Math.max(0, effectivePaid - effectiveRefunded);

              const dynamicVisaDeadlineText = (() => {
                if (!isVisaOptedIn) return null;
                if (b.visaDeadline) {
                  return new Date(b.visaDeadline).toLocaleDateString('vi-VN');
                }
                if (b.departureDate) {
                  const d = new Date(b.departureDate);
                  if (!isNaN(d.getTime())) {
                    d.setDate(d.getDate() - (tourVisaLeadDays[b.tourId] ?? 10));
                    return d.toLocaleDateString('vi-VN');
                  }
                }
                return null;
              })();

              return (
                <div
                  key={b.id}
                  className="bg-white rounded-3xl border border-[#E6E1DA] shadow-card hover:border-[#CBD5E1] transition-all duration-300 overflow-hidden flex flex-col md:flex-row group"
                >
                  <div
                    onClick={() => b.tourId && navigate(`/tours/${b.tourId}`)}
                    title="Xem chi tiết tour"
                    className="md:w-56 h-48 md:h-auto bg-white overflow-hidden flex-shrink-0 relative cursor-pointer"
                  >
                    <img
                      src={
                        b.tourThumbnailUrl ||
                        'https://images.unsplash.com/photo-1508804185872-d7badad00f7d?auto=format&fit=crop&w=500&q=80'
                      }
                      alt={b.tourTitle}
                      className={`h-full w-full object-cover group-hover:scale-105 transition-transform duration-500 ${
                        isCancelledOrRefunded ? 'grayscale opacity-75' : ''
                      }`}
                    />
                    <div className="absolute inset-0 bg-gradient-to-t from-black/60 via-transparent to-transparent md:hidden" />
                  </div>

                  <div className="p-6 flex-1 flex flex-col justify-between space-y-4">
                    <div className="space-y-2.5">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-[11px] font-bold font-mono text-[#0D9488] bg-cyan-500/10 border border-cyan-500/20 px-3 py-1 rounded-full">
                            MÃ ĐƠN: {b.bookingCode}
                          </span>
                          {isVisaOptedIn ? (
                            <span className="inline-flex items-center gap-1 text-[11px] font-bold text-indigo-700 bg-indigo-50 border border-indigo-200 px-2.5 py-0.5 rounded-full">
                              <Globe className="h-3 w-3" />
                              Ủy quyền Visa{b.visaFee && b.visaFee > 0 ? ` (+${b.visaFee.toLocaleString('vi-VN')} đ)` : ''}
                            </span>
                          ) : tourNeedsVisa ? (
                            <span className="inline-flex items-center gap-1 text-[11px] font-bold text-slate-600 bg-slate-100 border border-slate-200 px-2.5 py-0.5 rounded-full">
                              <Globe className="h-3 w-3" />
                              Visa tự túc
                            </span>
                          ) : null}
                        </div>
                        <span className={`text-[11px] font-bold px-3 py-1 rounded-full border ${badge.style}`}>
                          {badge.label}
                        </span>
                      </div>

                      <div className="flex flex-wrap items-start justify-between gap-2">
                        <h3
                          onClick={() => b.tourId && navigate(`/tours/${b.tourId}`)}
                          className="text-base font-extrabold text-[#0F172A] uppercase leading-snug hover:text-[#0D9488] hover:underline transition-colors cursor-pointer"
                        >
                          {b.tourTitle}
                        </h3>
                        {b.tourId && (
                          <button
                            type="button"
                            onClick={() => navigate(`/tours/${b.tourId}`)}
                            className="shrink-0 text-[11px] font-bold text-[#0D9488] hover:text-[#0B3B49] hover:underline cursor-pointer"
                          >
                            Xem chi tiết tour →
                          </button>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-4 gap-3 text-xs text-[#475569] pt-1">
                        <div>
                          Khởi hành:{' '}
                          <strong className="text-[#0B3B49] font-bold block">{b.departureDate || 'Theo lịch hẹn'}</strong>
                        </div>
                        <div>
                          Số khách:{' '}
                          <strong className="text-[#0F172A] font-semibold block">
                            {b.numberOfAdults} NL, {b.numberOfChildren} TE
                          </strong>
                        </div>
                        <div>
                          Tổng tiền:{' '}
                          <strong className="text-[#D95D39] font-black text-sm block">
                            {b.totalPrice?.toLocaleString('vi-VN')} đ
                          </strong>
                        </div>
                        <div>
                          Ngày đặt:{' '}
                          <span className="text-[#526071] block">
                            {b.createdAt ? new Date(b.createdAt).toLocaleDateString('vi-VN') : '—'}
                          </span>
                        </div>
                      </div>

                      <div className="flex items-center gap-2 pt-1 text-xs">
                        <span className="text-[#526071]">Đơn vị tổ chức:</span>
                        <span className="font-bold text-[#0D9488] flex items-center gap-1.5 bg-sky-500/10 px-2.5 py-0.5 rounded-lg border border-sky-500/20">
                          <Building2 className="w-3.5 h-3.5" />
                          {b.vendorName || tourVendors[b.tourId] || 'SmartTravel Partner'}
                        </span>
                      </div>

                      {/* Deposited 30% Notice */}
                      {b.status === 'DEPOSITED' && (
                        <div className="mt-3 bg-amber-500/10 border border-amber-500/30 rounded-2xl p-3.5 flex items-start gap-3">
                          <div className="h-7 w-7 rounded-full bg-amber-500/20 flex items-center justify-center flex-shrink-0">
                            <Sparkles className="h-4 w-4 text-amber-700" />
                          </div>
                          <div className="space-y-0.5">
                            <h4 className="font-bold text-amber-700 text-xs uppercase">
                              Đã đặt cọc giữ chỗ 30% (Chỗ ngồi & phòng đã được bảo đảm)
                            </h4>
                            <p className="text-[11px] text-amber-800/90 leading-relaxed">
                              Đã thanh toán cọc:{' '}
                              <strong className="text-[#0F172A]">
                                {(b.depositAmount || Math.round(b.totalPrice * 0.3)).toLocaleString('vi-VN')} đ
                              </strong>{' '}
                              • Số tiền còn lại cần nộp:{' '}
                              <strong className="text-[#D95D39] font-bold">
                                {(b.remainingAmount || b.totalPrice - Math.round(b.totalPrice * 0.3)).toLocaleString('vi-VN')} đ
                              </strong>
                              . Vui lòng hoàn tất trước ngày khởi hành tối thiểu 03 - 07 ngày (hoặc theo hạn hồ sơ Visa)!
                            </p>
                          </div>
                        </div>
                      )}

                      {/* Pending Payment Warning */}
                      {b.status === 'PENDING' && (
                        <div className="mt-3 bg-amber-500/10 border border-amber-500/40 rounded-xl p-3 flex items-start gap-3">
                          <div className="h-7 w-7 rounded-full bg-amber-500/20 flex items-center justify-center flex-shrink-0">
                            <QrCode className="h-4 w-4 text-amber-700" />
                          </div>
                          <div className="space-y-0.5">
                            <h4 className="font-bold text-amber-700 text-xs uppercase">Chờ thanh toán</h4>
                            <p className="text-[11px] text-amber-800/80 leading-relaxed">
                              Đơn hàng đang được giữ chỗ tạm thời. Vui lòng hoàn tất thanh toán ngay để tránh hệ thống tự động hủy giữ chỗ.
                            </p>
                          </div>
                        </div>
                      )}

                      {/* Cancelled / Refunded Financial Summary */}
                      {isCancelledOrRefunded && (
                        <div className="mt-3 bg-rose-50/70 border border-rose-200 rounded-xl p-3.5 text-xs space-y-1.5">
                          <div className="font-bold text-rose-800 flex flex-wrap items-center justify-between gap-2">
                            <span className="flex flex-wrap items-center gap-2">
                              {b.status === 'REFUNDED' ? 'Đã xử lý hủy đơn & hoàn tiền' : 'Đơn hàng đã bị hủy'}
                              {(b.cancelledBy === 'VENDOR' || b.cancelledBy === 'ADMIN') && (
                                <span className="px-2 py-0.5 rounded-full bg-amber-100 border border-amber-300 text-amber-900 text-[10px] font-extrabold">
                                  Hủy bởi Đại lý • Đủ điều kiện hoàn 100%
                                </span>
                              )}
                            </span>
                            {b.cancelledAt && (
                              <span className="text-[11px] font-medium text-rose-600">
                                Thời điểm hủy: {new Date(b.cancelledAt).toLocaleString('vi-VN')}
                              </span>
                            )}
                          </div>
                          {b.cancellationReason && (
                            <p className="text-[11px] text-slate-700">Lý do: {b.cancellationReason}</p>
                          )}
                          <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 pt-1 text-[11px]">
                            <div>
                              Đã thanh toán:{' '}
                              <strong className="text-slate-900">{effectivePaid.toLocaleString('vi-VN')} đ</strong>
                            </div>
                            <div>
                              Đã hoàn trả:{' '}
                              <strong className="text-emerald-700">{effectiveRefunded.toLocaleString('vi-VN')} đ</strong>
                            </div>
                            <div>
                              Phí hủy / Giữ lại:{' '}
                              <strong className="text-rose-700">{retainedFee.toLocaleString('vi-VN')} đ</strong>
                            </div>
                          </div>
                        </div>
                      )}

                      {/* P1-11: CHỈ hiển thị cảnh báo nộp hồ sơ Visa khi đơn đã thanh toán tối thiểu cọc 30% (không hiện cho đơn PENDING/CANCELLED) */}
                      {isVisaOptedIn && ['DEPOSITED', 'CONFIRMED', 'PAID'].includes(b.status) && (
                        <div className="mt-3 bg-rose-50 border border-rose-300 rounded-xl p-3 flex items-start gap-3">
                          <div className="h-7 w-7 rounded-full bg-rose-100 flex items-center justify-center flex-shrink-0">
                            <Globe className="h-4 w-4 text-rose-600" />
                          </div>
                          <div className="space-y-0.5">
                            <h4 className="font-bold text-rose-800 text-xs uppercase">
                              Cảnh báo: Hạn chót nộp hồ sơ Visa sắp tới
                            </h4>
                            <p className="text-[11px] text-rose-700 leading-relaxed">
                              Tour của bạn có sử dụng dịch vụ ủy quyền làm Visa
                              {dynamicVisaDeadlineText ? (
                                <>
                                  {' '}
                                  — hạn chót gửi bản mềm cho Đại lý trước ngày <strong>{dynamicVisaDeadlineText}</strong>
                                </>
                              ) : (
                                ''
                              )}
                              . Vui lòng bấm vào &quot;Hồ sơ Visa&quot; bên dưới để tải giấy tờ cho chuyên viên Đại lý sơ duyệt kịp tiến độ nộp Lãnh sự!
                            </p>
                          </div>
                        </div>
                      )}
                    </div>

                    <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-[#E6E1DA]">
                      <div className="flex flex-wrap items-center gap-2 sm:gap-2.5">
                        {b.status === 'PENDING' && (() => {
                          const remSec = getPendingRemainingSeconds(b);
                          const mm = String(Math.floor(remSec / 60)).padStart(2, '0');
                          const ss = String(remSec % 60).padStart(2, '0');
                          return (
                            <>
                              <button
                                type="button"
                                disabled={remSec === 0}
                                onClick={() => setPaymentBooking(b)}
                                className="rounded-xl bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-400 hover:to-teal-400 disabled:opacity-45 disabled:cursor-not-allowed text-white px-4 py-2.5 text-xs font-bold transition flex items-center gap-1.5 shadow-[0_0_15px_rgba(16,185,129,0.3)] cursor-pointer"
                              >
                                <QrCode className="h-4 w-4" />
                                {remSec > 0 ? `Thanh Toán Ngay (${mm}:${ss})` : 'Đã hết hạn giữ chỗ 3 phút'}
                              </button>
                              <span className="inline-flex items-center gap-1 rounded-lg bg-amber-50 border border-amber-200 px-2.5 py-1.5 text-[11px] font-bold text-amber-800">
                                <Clock className="h-3.5 w-3.5" />
                                {remSec > 0
                                  ? `Giữ chỗ còn ${mm}:${ss}`
                                  : 'Đang tự hủy & hoàn chỗ...'}
                              </span>
                            </>
                          );
                        })()}

                        {['DEPOSITED', 'CONFIRMED', 'PAID', 'CHECKED_IN', 'COMPLETED'].includes(b.status) && (
                          <>
                            {b.status === 'DEPOSITED' && (
                              <button
                                type="button"
                                onClick={() => setRemainingPaymentBooking(b)}
                                className="rounded-xl bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-400 hover:to-teal-400 text-white px-4 py-2.5 text-xs font-bold transition flex items-center gap-1.5 shadow-[0_0_15px_rgba(16,185,129,0.3)] cursor-pointer"
                              >
                                <CreditCard className="h-4 w-4" /> Thanh Toán 70% Còn Lại
                              </button>
                            )}
                            <button
                              type="button"
                              onClick={() => setSelectedTicket(b)}
                              className="rounded-xl bg-gradient-to-r from-sky-500 to-cyan-500 hover:from-sky-400 hover:to-cyan-400 text-white px-4 py-2.5 text-xs font-bold transition flex items-center gap-1.5 shadow-[0_0_15px_rgba(14,165,233,0.3)] cursor-pointer"
                            >
                              <QrCode className="h-4 w-4" /> Xem Vé QR Code
                            </button>
                            <button
                              type="button"
                              onClick={() => handleDownloadInvoice(b)}
                              disabled={downloadingInvoice === b.bookingCode}
                              className="rounded-xl border border-sky-500/40 bg-sky-500/10 hover:bg-sky-500/20 text-[#0B3B49] px-3.5 py-2.5 text-xs font-bold transition flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
                              title="Tải về hóa đơn điện tử dạng PDF"
                            >
                              <FileText className="h-4 w-4" />
                              {downloadingInvoice === b.bookingCode ? 'Đang tải...' : 'Tải Hóa Đơn PDF'}
                            </button>
                          </>
                        )}

                        {/* Cho phép tải chứng từ PDF có dấu ĐÃ HỦY / ĐÃ HOÀN TIỀN cho các đơn đã từng thanh toán */}
                        {isCancelledOrRefunded && effectivePaid > 0 && (
                          <button
                            type="button"
                            onClick={() => handleDownloadInvoice(b)}
                            disabled={downloadingInvoice === b.bookingCode}
                            className="rounded-xl border border-rose-300 bg-rose-50 hover:bg-rose-100 text-rose-800 px-3.5 py-2.5 text-xs font-bold transition flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
                            title="Tải chứng từ PDF có đóng dấu trạng thái hủy/hoàn tiền"
                          >
                            <FileText className="h-4 w-4" />
                            {downloadingInvoice === b.bookingCode ? 'Đang tải...' : 'Tải Hóa Đơn Đã Hủy (PDF)'}
                          </button>
                        )}

                        {/* P1-11: CHỈ hiển thị nút Hồ sơ Visa khi đơn ủy quyền Visa đã thanh toán tối thiểu cọc 30% (ẩn với PENDING/CANCELLED/REFUNDED) */}
                        {isVisaOptedIn && ['DEPOSITED', 'CONFIRMED', 'PAID', 'CHECKED_IN', 'COMPLETED'].includes(b.status) && (
                          <button
                            type="button"
                            onClick={() => handleOpenVisaTracker(b)}
                            className="rounded-xl bg-gradient-to-r from-blue-600 to-indigo-600 hover:from-blue-500 hover:to-indigo-500 text-white px-4 py-2.5 text-xs font-bold transition flex items-center gap-1.5 shadow-[0_0_15px_rgba(59,130,246,0.3)] cursor-pointer"
                          >
                            <Globe className="h-4 w-4" /> Hồ sơ Visa
                          </button>
                        )}

                        {b.status === 'COMPLETED' && (
                          <button
                            type="button"
                            onClick={() => navigate(`/tours/${b.tourId || 6}?tab=reviews`)}
                            className="rounded-xl bg-amber-500/20 border border-amber-500/40 text-amber-800 hover:bg-amber-500/30 px-4 py-2.5 text-xs font-bold transition flex items-center gap-1.5 cursor-pointer"
                          >
                            <Star className="h-4 w-4 fill-amber-300 text-amber-800" /> Viết Đánh Giá
                          </button>
                        )}
                      </div>

                      {/* LỖI-05: Tách biệt nút Hủy Tour (đơn còn hiệu lực) vs Ẩn khỏi lịch sử (đơn COMPLETED/CANCELLED/REFUNDED) */}
                      <div className="flex items-center gap-2">
                        {canCancel && (
                          <button
                            type="button"
                            disabled={cancellingId === b.id}
                            onClick={() => handleCancelBooking(b)}
                            className="rounded-xl border border-rose-500/30 bg-rose-500/10 text-rose-700 hover:bg-rose-500/20 px-4 py-2.5 text-xs font-bold transition flex items-center gap-1 cursor-pointer disabled:opacity-50"
                          >
                            <XCircle className="h-4 w-4" />
                            {cancellingId === b.id ? 'Đang hủy...' : 'Hủy Tour'}
                          </button>
                        )}

                        {canSoftHide && (
                          <button
                            type="button"
                            disabled={hidingId === b.id}
                            onClick={() => handleHideBooking(b)}
                            className="rounded-xl border border-slate-300 bg-slate-100 text-slate-700 hover:bg-slate-200 px-3.5 py-2.5 text-xs font-bold transition flex items-center gap-1.5 cursor-pointer disabled:opacity-50"
                            title="Ẩn đơn hàng này khỏi danh sách lịch sử cá nhân (không xóa dữ liệu hệ thống)"
                          >
                            <EyeOff className="h-3.5 w-3.5" />
                            {hidingId === b.id ? 'Đang ẩn...' : 'Ẩn khỏi lịch sử'}
                          </button>
                        )}
                      </div>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        {/* PAYMENT QR MODAL */}
        <PaymentQrModal
          isOpen={!!paymentBooking}
          onClose={() => setPaymentBooking(null)}
          booking={paymentBooking}
          onPaymentSuccess={handlePaymentSuccess}
        />

        {/* REMAINING 70% PAYMENT MODAL */}
        <PaymentQrModal
          isOpen={!!remainingPaymentBooking}
          onClose={() => setRemainingPaymentBooking(null)}
          booking={remainingPaymentBooking}
          isRemainingPayment={true}
          customAmount={remainingPaymentBooking?.remainingAmount}
          onPaymentSuccess={handleRemainingPaymentSuccess}
        />

        {/* E-TICKET QR MODAL */}
        {selectedTicket &&
          createPortal(
            <div className="fixed inset-0 z-[99999] bg-black/80 backdrop-blur-md flex items-start justify-center p-3 sm:p-6 overflow-y-auto animate-in fade-in">
              <div className="bg-white border border-[#CBD5E1] rounded-3xl max-w-md w-full p-5 sm:p-6 space-y-4 shadow-card text-[#0F172A] max-h-[92vh] overflow-y-auto my-auto">
                <div className="flex items-center justify-between border-b border-[#E6E1DA] pb-3">
                  <div className="flex items-center gap-2 text-[#0D9488] font-bold text-base">
                    <QrCode className="h-5 w-5" /> Vé Điện Tử E-Ticket
                  </div>
                  <button
                    type="button"
                    onClick={() => setSelectedTicket(null)}
                    className="p-1 rounded-lg text-[#526071] hover:text-[#0F172A] hover:bg-[#F4F1EC] transition font-bold"
                  >
                    ✕
                  </button>
                </div>

                {selectedTicket.status === 'DEPOSITED' && (
                  <div className="bg-amber-500/10 border border-amber-500/30 rounded-2xl p-3 flex items-center justify-between gap-2 text-xs">
                    <div>
                      <div className="font-bold text-amber-700 flex items-center gap-1">
                        <Sparkles className="h-3.5 w-3.5" /> Vé giữ chỗ tạm thời (Cọc 30%)
                      </div>
                      <div className="text-[11px] text-amber-800/80">
                        Còn lại:{' '}
                        <strong className="text-[#D95D39] font-bold">
                          {(
                            selectedTicket.remainingAmount ||
                            selectedTicket.totalPrice - Math.round(selectedTicket.totalPrice * 0.3)
                          ).toLocaleString('vi-VN')}{' '}
                          đ
                        </strong>
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => {
                        const target = selectedTicket;
                        setSelectedTicket(null);
                        setRemainingPaymentBooking(target);
                      }}
                      className="px-3 py-1.5 rounded-xl bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-400 hover:to-teal-400 text-white font-bold text-[11px] transition cursor-pointer whitespace-nowrap"
                    >
                      Thanh toán 70%
                    </button>
                  </div>
                )}

                <div className="text-center space-y-3.5">
                  <div className="bg-white p-3.5 rounded-2xl border border-[#CBD5E1] inline-block shadow-xl">
                    <img
                      src={
                        selectedTicket.qrCodeUrl ||
                        `https://api.qrserver.com/v1/create-qr-code/?size=250x250&data=${selectedTicket.bookingCode}`
                      }
                      alt="E-Ticket QR"
                      className="h-40 w-40 sm:h-44 sm:w-44 rounded-xl mx-auto"
                    />
                  </div>

                  <div className="space-y-0.5">
                    <div className="text-[11px] font-bold text-[#526071] tracking-wider">MÃ VÉ ĐIỆN TỬ</div>
                    <div className="text-xl font-black font-mono text-[#0D9488] tracking-widest">
                      {selectedTicket.bookingCode}
                    </div>
                  </div>

                  <div className="bg-[#FAF8F5] border border-[#E6E1DA] p-4 rounded-2xl text-left text-xs text-[#475569] space-y-1.5">
                    <div className="font-extrabold text-[#0F172A] uppercase text-[12px] line-clamp-1">
                      {selectedTicket.tourTitle}
                    </div>
                    <div>
                      Khách hàng: <strong className="text-[#0F172A]">{selectedTicket.contactName}</strong>
                    </div>
                    <div>
                      Khởi hành:{' '}
                      <strong className="text-[#0D9488] font-bold">{selectedTicket.departureDate || 'Theo lịch hẹn'}</strong>
                    </div>
                    <div>
                      Đơn vị tổ chức:{' '}
                      <strong className="text-[#0B3B49] font-semibold">
                        {selectedTicket.vendorName || tourVendors[selectedTicket.tourId] || 'SmartTravel Partner'}
                      </strong>
                    </div>
                    <div>
                      Số lượng:{' '}
                      <strong className="text-[#0F172A]">
                        {selectedTicket.numberOfAdults} Người lớn, {selectedTicket.numberOfChildren} Trẻ em
                      </strong>
                    </div>
                    {selectedTicket.status === 'DEPOSITED' && (
                      <div className="text-amber-700 font-semibold pt-1 border-t border-[#E6E1DA]">
                        Trạng thái vé: Đã cọc 30% • Cần tất toán 70% trước ngày đi
                      </div>
                    )}
                  </div>
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => handleResendETicket(selectedTicket.bookingCode, selectedTicket)}
                    disabled={sendingEmail}
                    className="rounded-xl bg-gradient-to-r from-sky-500 to-cyan-500 hover:from-sky-400 hover:to-cyan-400 text-white py-2 text-[11px] font-bold transition flex items-center justify-center gap-1 cursor-pointer disabled:opacity-50"
                  >
                    <Mail className="h-3.5 w-3.5" />
                    {sendingEmail ? 'Đang gửi...' : 'Gửi lại Vé'}
                  </button>
                  <button
                    type="button"
                    onClick={() => handleDownloadInvoice(selectedTicket)}
                    disabled={downloadingInvoice === selectedTicket.bookingCode}
                    className="rounded-xl border border-sky-500/40 bg-sky-500/10 hover:bg-sky-500/20 text-[#0B3B49] py-2 text-[11px] font-bold transition flex items-center justify-center gap-1 cursor-pointer disabled:opacity-50"
                  >
                    <Download className="h-3.5 w-3.5" />
                    {downloadingInvoice === selectedTicket.bookingCode ? 'Đang tải...' : 'Tải Hóa Đơn'}
                  </button>
                  <button
                    type="button"
                    onClick={() => handleResendInvoice(selectedTicket.bookingCode, selectedTicket)}
                    disabled={resendingInvoice === selectedTicket.bookingCode}
                    className="rounded-xl border border-emerald-500/40 bg-emerald-500/10 hover:bg-emerald-500/20 text-emerald-700 py-2 text-[11px] font-bold transition flex items-center justify-center gap-1 cursor-pointer disabled:opacity-50"
                  >
                    <FileText className="h-3.5 w-3.5" />
                    {resendingInvoice === selectedTicket.bookingCode ? 'Đang gửi...' : 'Gửi Hóa Đơn'}
                  </button>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedTicket(null)}
                  className="w-full rounded-xl bg-[#F4F1EC] hover:bg-[#E6F4F1] text-[#0F172A] py-2 text-xs font-bold transition cursor-pointer"
                >
                  Đóng
                </button>
              </div>
            </div>,
            document.body
          )}

        {/* VISA TRACKER MODAL */}
        {selectedVisaBooking &&
          createPortal(
            <div className="fixed inset-0 z-[9999] bg-black/60 backdrop-blur-sm flex items-center justify-center p-2.5 sm:p-4 animate-in fade-in">
              <div className="bg-white border border-[#E6E1DA] rounded-2xl sm:rounded-3xl max-w-3xl w-full p-4 sm:p-6 shadow-2xl text-[#0F172A] overflow-y-auto max-h-[92dvh]">
                <div className="flex items-center justify-between border-b border-[#E6E1DA] pb-3 mb-4">
                  <div className="flex items-center gap-2 text-[#0B3B49] font-extrabold text-base">
                    <Globe className="h-5 w-5 text-[#0D9488]" /> Quản lý Hồ sơ Visa
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      setSelectedVisaBooking(null);
                      setVisaApp(null);
                    }}
                    className="p-1.5 rounded-lg text-[#526071] hover:text-[#0F172A] hover:bg-[#F4F1EC] transition font-bold cursor-pointer"
                  >
                    ✕
                  </button>
                </div>

                {loadingVisa ? (
                  <div className="py-12 flex justify-center">
                    <div className="h-8 w-8 animate-spin rounded-full border-4 border-[#0D9488] border-t-transparent"></div>
                  </div>
                ) : visaApp ? (
                  <div className="text-[#0F172A]">
                    <MyVisaTracker
                      application={visaApp}
                      requirements={visaReqs}
                      onUploadFile={async (reqId, file) => {
                        const updatedApp = await visaService.uploadDocument(visaApp.id, reqId, file);
                        setVisaApp(updatedApp);
                      }}
                      onSubmitApplication={async () => {
                        const updatedApp = await visaService.submitApplication(visaApp.id);
                        setVisaApp(updatedApp);
                      }}
                    />
                  </div>
                ) : visaReqs.length > 0 ? (
                  <div className="text-center py-12 text-[#526071] space-y-4">
                    <Globe className="h-12 w-12 mx-auto mb-3 text-[#0D9488] opacity-85" />
                    <p className="text-[#0F172A] text-lg font-bold">Hồ sơ ủy quyền xin Visa chưa được khởi tạo.</p>
                    <p className="text-sm">
                      Tour này cần cung cấp {visaReqs.length} loại giấy tờ bản mềm để chuyên viên Đại lý sơ duyệt.
                    </p>
                    <button
                      type="button"
                      onClick={async () => {
                        try {
                          setLoadingVisa(true);
                          const created = await visaService.createApplication(selectedVisaBooking.id);
                          setVisaApp(created);
                        } catch (e: any) {
                          alert(e?.response?.data?.message || e?.message || 'Lỗi khi khởi tạo hồ sơ Visa!');
                        } finally {
                          setLoadingVisa(false);
                        }
                      }}
                      className="mt-4 bg-[#0B3B49] hover:bg-[#0F5264] text-white font-bold py-2.5 px-6 rounded-xl transition shadow-md cursor-pointer"
                    >
                      Tạo Hồ Sơ Xin Visa Ngay
                    </button>
                  </div>
                ) : (
                  <div className="text-center py-12 text-[#526071]">
                    <Globe className="h-12 w-12 mx-auto mb-3 opacity-50" />
                    <p>Tour này không yêu cầu hồ sơ Visa.</p>
                  </div>
                )}
              </div>
            </div>,
            document.body
          )}
      </div>
    </div>
  );
};
