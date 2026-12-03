import React, { useState, useEffect } from 'react';
import { 
  ShoppingBag, 
  QrCode, 
  Search, 
  CheckCircle, 
  XCircle, 
  User, 
  Phone, 
  Mail, 
  Check, 
  RefreshCw,
  Globe
} from 'lucide-react';
import { bookingService } from '../../services/bookingService';
import { tourService } from '../../services/tourService';
import { Booking } from '../../types/booking';
import { Tour } from '../../types/tour';

export const VendorBookingManagementPage: React.FC = () => {
  const [bookings, setBookings] = useState<Booking[]>([]);
  const [loading, setLoading] = useState(true);
  const [filterStatus, setFilterStatus] = useState<string>('ALL');
  const [searchQuery, setSearchQuery] = useState('');

  // QR Check-in verification modal state
  const [showQrModal, setShowQrModal] = useState(false);
  const [qrCodeInput, setQrCodeInput] = useState('');
  const [verificationResult, setVerificationResult] = useState<{
    success: boolean;
    message: string;
    booking?: Booking;
    requiresDepositCollection?: boolean;
  } | null>(null);
  const [processingCheckIn, setProcessingCheckIn] = useState(false);

  // Refund Modal State
  const [selectedRefundBooking, setSelectedRefundBooking] = useState<Booking | null>(null);
  const [refundPercent, setRefundPercent] = useState<number>(100);
  const [refundSuccessMsg, setRefundSuccessMsg] = useState<string | null>(null);
  const [processingRefund, setProcessingRefund] = useState(false);

  // Vendor Cancellation Modal State (Mục 7: tách biệt hủy do Đại lý + lý do + email thông báo)
  const [cancelModalBooking, setCancelModalBooking] = useState<Booking | null>(null);
  const [vendorCancelReason, setVendorCancelReason] = useState<string>('');
  const [cancellingBooking, setCancellingBooking] = useState<boolean>(false);

  const getEffectivePaid = (b: Booking): number => {
    if (b.paidAmount !== undefined && b.paidAmount !== null) {
      return Math.max(0, Number(b.paidAmount));
    }
    if (b.status === 'PENDING') return 0;
    if (b.status === 'DEPOSITED') {
      return b.depositAmount && b.depositAmount > 0 ? b.depositAmount : Math.round((b.totalPrice || 0) * 0.3);
    }
    if (b.status === 'CANCELLED' || b.status === 'REFUNDED') return 0;
    return b.totalPrice || 0;
  };

  useEffect(() => {
    fetchBookings();
  }, []);

  const fetchBookings = async () => {
    setLoading(true);
    try {
      const [toursRes, res] = await Promise.all([
        tourService.getMyTours(),
        bookingService.getVendorBookings(),
      ]);
      const myTourIds = new Set((toursRes.data || []).map((t: Tour) => t.id));
      const rawList: Booking[] = res.success && Array.isArray(res.data) ? res.data : [];
      setBookings(rawList.filter((b) => !myTourIds.size || (b.tourId && myTourIds.has(b.tourId))));
    } catch (err) {
      console.error('Lỗi tải danh sách đơn đặt tour của Vendor:', err);
      setBookings([]);
    } finally {
      setLoading(false);
    }
  };

  const updateLocalBooking = (bookingId: number, updated: Partial<Booking>) => {
    setBookings((prev) =>
      prev.map((b) => (b.id === bookingId ? { ...b, ...updated } : b))
    );
  };

  const handleUpdateStatus = async (bookingId: number, newStatus: any, reason?: string): Promise<boolean> => {
    try {
      const res = await bookingService.updateBookingStatus(bookingId, newStatus, reason);
      updateLocalBooking(bookingId, res?.data || { status: newStatus, cancellationReason: reason });
      return true;
    } catch (err: any) {
      const msg = err?.response?.data?.message || 'Không thể cập nhật trạng thái đơn đặt tour.';
      alert(msg);
      console.error('Lỗi khi gửi API cập nhật trạng thái:', err);
      return false;
    }
  };

  const handleConfirmVendorCancel = async () => {
    if (!cancelModalBooking || cancellingBooking) return;
    if (!vendorCancelReason.trim()) {
      alert('Vui lòng nhập hoặc chọn lý do hủy đơn để gửi thông báo minh bạch cho khách hàng.');
      return;
    }
    setCancellingBooking(true);
    try {
      const ok = await handleUpdateStatus(cancelModalBooking.id, 'CANCELLED', vendorCancelReason.trim());
      if (ok) {
        alert(
          `Đã hủy đơn ${cancelModalBooking.bookingCode} và gửi email thông báo kèm lý do cho khách hàng ${cancelModalBooking.contactName || cancelModalBooking.userName}. Bản ghi đơn hàng vẫn được lưu trên sổ sách để đối soát hoàn tiền 100%.`
        );
        setCancelModalBooking(null);
        setVendorCancelReason('');
      }
    } finally {
      setCancellingBooking(false);
    }
  };

  const handleProcessRefund = async () => {
    if (!selectedRefundBooking || processingRefund) return;
    const paidBase = getEffectivePaid(selectedRefundBooking);
    const refundAmt = Math.round((paidBase * refundPercent) / 100);
    setProcessingRefund(true);
    try {
      const res = await bookingService.refundBooking(selectedRefundBooking.id, refundPercent);
      updateLocalBooking(selectedRefundBooking.id, res?.data || {
        status: 'REFUNDED',
        paidAmount: paidBase,
        refundedAmount: refundAmt,
      });
      setRefundSuccessMsg(
        `Đã xác nhận hoàn tiền thành công ${refundAmt.toLocaleString('vi-VN')} đ (${refundPercent}% của ${paidBase.toLocaleString('vi-VN')} đ thực thu) và gửi email thông báo cho khách hàng!`
      );
      setTimeout(() => {
        setSelectedRefundBooking(null);
        setRefundSuccessMsg(null);
      }, 2200);
    } catch (err: any) {
      alert(err?.response?.data?.message || 'Không thể xử lý hoàn tiền lúc này.');
    } finally {
      setProcessingRefund(false);
    }
  };

  const handleCheckIn = async (booking: Booking, collectRemainingDeposit = false): Promise<boolean> => {
    setProcessingCheckIn(true);
    try {
      const res = await bookingService.checkInBooking(booking.id, collectRemainingDeposit);
      const updated = res?.data || {
        ...booking,
        status: 'CHECKED_IN' as const,
        remainingAmount: collectRemainingDeposit ? 0 : booking.remainingAmount,
      };
      updateLocalBooking(booking.id, updated);
      return true;
    } catch (err: any) {
      const msg = err?.response?.data?.message || 'Không thể Check-in đơn đặt tour này.';
      alert(msg);
      return false;
    } finally {
      setProcessingCheckIn(false);
    }
  };

  const handleVerifyQrCode = async (e: React.FormEvent) => {
    e.preventDefault();
    setVerificationResult(null);

    const cleanInput = qrCodeInput.trim().toUpperCase();
    if (!cleanInput) return;

    // Search booking matching code or contained in QR payload
    const found = bookings.find(
      (b) =>
        b.bookingCode.toUpperCase() === cleanInput ||
        cleanInput.includes(b.bookingCode.toUpperCase())
    );

    if (found) {
      if (found.status === 'CANCELLED' || (found.status as string) === 'REFUNDED') {
        setVerificationResult({
          success: false,
          message: `CẢNH BÁO: Đơn hàng '${found.bookingCode}' đã bị HỦY / HOÀN TIỀN. Vui lòng không cho du khách làm thủ tục Check-in!`,
          booking: found,
        });
        return;
      }

      if (found.status === 'PENDING') {
        setVerificationResult({
          success: false,
          message: `Đơn hàng '${found.bookingCode}' chưa hoàn tất thanh toán (PENDING). Không thể Check-in!`,
          booking: found,
        });
        return;
      }

      if (found.status === 'CHECKED_IN') {
        setVerificationResult({
          success: true,
          message: `Đơn hàng '${found.bookingCode}' đã được Check-in trước đó (Khách đang tham gia chuyến đi).`,
          booking: found,
        });
        return;
      }

      if (found.status === 'COMPLETED') {
        setVerificationResult({
          success: true,
          message: `Đơn hàng '${found.bookingCode}' đã hoàn thành chuyến đi trước đó (Vé đã sử dụng).`,
          booking: found,
        });
        return;
      }

      if (found.status === 'DEPOSITED') {
        const depAmt = (found.depositAmount || Math.round(found.totalPrice * 0.3)).toLocaleString('vi-VN');
        const remAmt = (found.remainingAmount || (found.totalPrice - Math.round(found.totalPrice * 0.3))).toLocaleString('vi-VN');
        setVerificationResult({
          success: false,
          requiresDepositCollection: true,
          message: `Khách hàng ${found.contactName || found.userName} mới đặt cọc 30% (${depAmt} đ), còn nợ 70% (${remAmt} đ). Vui lòng thu đủ số tiền còn lại rồi bấm nút xác nhận Check-in bên dưới.`,
          booking: found,
        });
        return;
      }

      // Valid PAID/CONFIRMED -> transition to CHECKED_IN (not COMPLETED yet)
      const ok = await handleCheckIn(found, false);
      if (ok) {
        setVerificationResult({
          success: true,
          message: `Xác nhận Check-in thành công! Khách hàng ${found.contactName || found.userName} đã lên tour (Trạng thái: Đang đi tour). Sau khi kết thúc chuyến đi, hãy bấm "Hoàn thành đợt khởi hành" tại mục Lịch khởi hành.`,
          booking: { ...found, status: 'CHECKED_IN' },
        });
      }
    } else {
      setVerificationResult({
        success: false,
        message: `Mã vé / QR Code '${cleanInput}' không tồn tại hoặc không thuộc quản lý của bạn.`,
      });
    }
  };

  const handleConfirmDepositAndCheckIn = async (booking: Booking) => {
    const ok = await handleCheckIn(booking, true);
    if (ok) {
      setVerificationResult({
        success: true,
        requiresDepositCollection: false,
        message: `Đã xác nhận thu đủ 70% còn lại và Check-in thành công cho khách ${booking.contactName || booking.userName}! (Trạng thái: Đã Check-in / Đang đi tour).`,
        booking: { ...booking, status: 'CHECKED_IN', remainingAmount: 0 },
      });
    }
  };

  const filteredBookings = bookings.filter((b) => {
    const matchesStatus =
      filterStatus === 'ALL' ||
      (filterStatus === 'DEPOSITED' && b.status === 'DEPOSITED') ||
      (filterStatus === 'PAID' && (b.status === 'PAID' || b.status === 'CONFIRMED' || b.status === 'DEPOSITED')) ||
      (filterStatus === 'CHECKED_IN' && b.status === 'CHECKED_IN') ||
      (filterStatus === 'COMPLETED' && b.status === 'COMPLETED') ||
      (filterStatus === 'CANCELLED' && (b.status === 'CANCELLED' || (b.status as string) === 'REFUNDED'));
    const q = searchQuery.toLowerCase();
    const matchesSearch =
      !q ||
      b.bookingCode.toLowerCase().includes(q) ||
      (b.contactName && b.contactName.toLowerCase().includes(q)) ||
      (b.contactPhone && b.contactPhone.toLowerCase().includes(q)) ||
      (b.tourTitle && b.tourTitle.toLowerCase().includes(q));

    return matchesStatus && matchesSearch;
  });

  return (
    <div className="mx-auto max-w-7xl space-y-8">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-3xl font-extrabold text-slate-900 flex items-center gap-3">
            <ShoppingBag className="h-8 w-8 text-emerald-600" /> Quản Lý Đơn Đặt Tour & QR Check-in
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Tiếp nhận danh sách khách đặt, kiểm tra mã QR vé điện tử khi khách check-in và xử lý đơn hủy
          </p>
        </div>

        <button
          onClick={() => {
            setShowQrModal(true);
            setVerificationResult(null);
            setQrCodeInput('');
          }}
          className="flex items-center gap-2 rounded-2xl bg-[#0B3B49] px-5 py-3 text-xs font-bold text-white shadow-lg hover:bg-[#0F5264] transition"
        >
          <QrCode className="h-4 w-4 text-emerald-700" /> Kiểm Tra Mã QR Check-in
        </button>
      </div>

      {/* FILTER & SEARCH BAR */}
      <div className="flex flex-col md:flex-row items-center justify-between gap-4 bg-white p-4 rounded-2xl border border-slate-200 shadow-sm">
        {/* Status filter tabs */}
        <div className="flex items-center gap-1.5 overflow-x-auto w-full md:w-auto">
          {[
            { id: 'ALL', label: 'Tất cả đơn' },
            { id: 'DEPOSITED', label: 'Đã cọc 30%' },
            { id: 'PAID', label: 'Chờ Check-in' },
            { id: 'CHECKED_IN', label: 'Đã Check-in (Đang đi)' },
            { id: 'COMPLETED', label: 'Đã hoàn thành tour' },
            { id: 'CANCELLED', label: 'Đã hủy / Hoàn tiền' },
          ].map((tab) => (
            <button
              key={tab.id}
              onClick={() => setFilterStatus(tab.id)}
              className={`px-3.5 py-2 rounded-xl text-xs font-bold whitespace-nowrap transition ${
                filterStatus === tab.id
                  ? 'bg-emerald-600 text-white shadow-md shadow-emerald-900/20'
                  : 'text-slate-600 hover:bg-slate-100'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>

        {/* Search input */}
        <div className="relative w-full md:w-72">
          <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-[#526071]" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Tìm theo mã đơn, khách, SĐT..."
            className="w-full pl-10 pr-4 py-2 rounded-xl border border-slate-200 text-xs font-medium focus:border-emerald-500 focus:outline-none bg-slate-50"
          />
        </div>
      </div>

      {/* BOOKINGS LIST */}
      <div className="rounded-3xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
        <div className="flex items-center justify-between border-b border-slate-100 pb-4">
          <h3 className="font-extrabold text-slate-900 text-base">Danh Sách Đơn Đặt Tour ({filteredBookings.length})</h3>
          <button
            onClick={fetchBookings}
            className="flex items-center gap-1 text-xs font-bold text-slate-500 hover:text-slate-800"
          >
            <RefreshCw className="h-3.5 w-3.5" /> Làm mới
          </button>
        </div>

        {loading ? (
          <div className="flex h-40 items-center justify-center">
            <div className="h-8 w-8 animate-spin rounded-full border-4 border-emerald-600 border-t-transparent"></div>
          </div>
        ) : filteredBookings.length === 0 ? (
          <div className="text-center py-12 text-[#526071] space-y-2">
            <ShoppingBag className="h-10 w-10 text-[#475569] mx-auto" />
            <p className="text-xs font-medium">Không tìm thấy đơn đặt tour nào phù hợp.</p>
          </div>
        ) : (
          <div className="divide-y divide-slate-100">
            {filteredBookings.map((b) => (
              <div key={b.id} className="py-5 flex flex-col lg:flex-row lg:items-center justify-between gap-6">
                {/* Left: Tour & Customer info */}
                <div className="flex items-start gap-4">
                  <img
                    src={b.tourThumbnailUrl || 'https://images.unsplash.com/photo-1488085061387-422e29b40080?auto=format&fit=crop&w=200&q=80'}
                    alt={b.tourTitle}
                    className="h-20 w-24 object-cover rounded-2xl border border-slate-200 flex-shrink-0"
                  />
                  <div className="space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="bg-slate-100 text-[#0F172A] text-[11px] font-black px-2.5 py-0.5 rounded-lg tracking-wider font-mono">
                        {b.bookingCode}
                      </span>
                      <span
                        className={`text-[10px] font-extrabold px-2.5 py-0.5 rounded-lg ${
                          b.status === 'DEPOSITED'
                            ? 'bg-amber-100 text-amber-800 border border-amber-300'
                            : b.status === 'PAID' || b.status === 'CONFIRMED'
                            ? 'bg-emerald-100 text-emerald-700'
                            : b.status === 'CHECKED_IN'
                            ? 'bg-cyan-100 text-cyan-800 border border-cyan-300'
                            : b.status === 'COMPLETED'
                            ? 'bg-blue-100 text-blue-700'
                            : b.status === 'CANCELLED'
                            ? 'bg-rose-100 text-rose-700'
                            : (b.status as string) === 'REFUNDED'
                            ? 'bg-purple-100 text-purple-700'
                            : 'bg-slate-100 text-slate-700'
                        }`}
                      >
                        {b.status === 'DEPOSITED'
                          ? 'ĐÃ CỌC 30% (CÒN NỢ 70%)'
                          : b.status === 'PAID' || b.status === 'CONFIRMED'
                          ? 'ĐÃ THANH TOÁN (CHỜ CHECK-IN)'
                          : b.status === 'CHECKED_IN'
                          ? 'ĐÃ CHECK-IN (ĐANG ĐI TOUR)'
                          : b.status === 'COMPLETED'
                          ? 'ĐÃ HOÀN THÀNH TOUR'
                          : b.status === 'CANCELLED'
                          ? getEffectivePaid(b) > 0
                            ? 'ĐÃ HỦY (ĐỐI SOÁT HOÀN TIỀN)'
                            : 'ĐÃ HỦY (CHƯA THANH TOÁN)'
                          : (b.status as string) === 'REFUNDED'
                          ? 'ĐÃ HOÀN TIỀN'
                          : 'CHỜ THANH TOÁN'}
                      </span>

                      {/* LỖI-02: Nhãn phân biệt rõ đơn Ủy quyền Visa vs Tự túc Visa */}
                      {b.visaOptIn ? (
                        <span className="inline-flex items-center gap-1 text-[10px] font-extrabold px-2.5 py-0.5 rounded-lg bg-indigo-100 text-indigo-800 border border-indigo-200">
                          <Globe className="h-3 w-3" />
                          ỦY QUYỀN VISA{b.visaFee && b.visaFee > 0 ? ` (+${b.visaFee.toLocaleString('vi-VN')} đ)` : ''}
                        </span>
                      ) : b.requiresVisa ? (
                        <span className="inline-flex items-center gap-1 text-[10px] font-extrabold px-2.5 py-0.5 rounded-lg bg-amber-50 text-amber-800 border border-amber-300">
                          <Globe className="h-3 w-3" />
                          TỰ TÚC VISA
                        </span>
                      ) : null}
                    </div>

                    <h4 className="text-sm font-black text-slate-900 line-clamp-1">{b.tourTitle}</h4>

                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-x-4 gap-y-1 text-xs text-slate-600 font-medium">
                      <span className="flex items-center gap-1.5">
                        <User className="h-3.5 w-3.5 text-[#526071]" /> {b.contactName || b.userName}
                      </span>
                      <span className="flex items-center gap-1.5">
                        <Phone className="h-3.5 w-3.5 text-[#526071]" /> {b.contactPhone}
                      </span>
                      <span className="flex items-center gap-1.5">
                        <Mail className="h-3.5 w-3.5 text-[#526071]" /> {b.contactEmail}
                      </span>
                    </div>
                  </div>
                </div>

                {/* Right: Pricing & Status Action buttons */}
                <div className="flex items-center justify-between lg:justify-end gap-6 border-t lg:border-t-0 pt-3 lg:pt-0 border-slate-100">
                  <div className="text-left lg:text-right">
                    <div className="text-xs text-slate-500 font-semibold">
                      {b.numberOfAdults} người lớn{b.numberOfChildren ? `, ${b.numberOfChildren} trẻ em` : ''}
                    </div>
                    <div className="text-base font-black text-rose-600">
                      {(b.totalPrice || 0).toLocaleString('vi-VN')} đ
                    </div>
                    {b.status === 'DEPOSITED' && (
                      <div className="text-[11px] text-amber-700 font-bold space-y-0.5 mt-0.5">
                        <div>Đã cọc 30%: {(b.depositAmount || Math.round(b.totalPrice * 0.3)).toLocaleString('vi-VN')} đ</div>
                        <div className="text-rose-600 font-extrabold">Còn nợ: {(b.remainingAmount || (b.totalPrice - Math.round(b.totalPrice * 0.3))).toLocaleString('vi-VN')} đ</div>
                      </div>
                    )}
                    {(b.status === 'CANCELLED' || (b.status as string) === 'REFUNDED') && (
                      <div className="text-[11px] font-semibold space-y-0.5 mt-0.5">
                        {(b.cancelledBy === 'VENDOR' || b.cancelledBy === 'ADMIN') && (
                          <div className="inline-block px-2 py-0.5 rounded-full bg-amber-100 text-amber-900 border border-amber-300 text-[10px] font-extrabold mb-0.5">
                            Hủy bởi Đại lý • Hoàn 100%
                          </div>
                        )}
                        <div className="text-slate-600">
                          Đã thu: <strong className="text-slate-900">{getEffectivePaid(b).toLocaleString('vi-VN')} đ</strong>
                        </div>
                        <div className="text-emerald-700">
                          Đã hoàn: <strong>{(b.refundedAmount || 0).toLocaleString('vi-VN')} đ</strong>
                        </div>
                        {Math.max(0, getEffectivePaid(b) - (b.refundedAmount || 0)) > 0 && (
                          <div className="text-amber-700 font-bold">
                            Giữ lại sổ sách: {Math.max(0, getEffectivePaid(b) - (b.refundedAmount || 0)).toLocaleString('vi-VN')} đ
                          </div>
                        )}
                        {b.cancellationReason && (
                          <div className="text-[10px] text-slate-500 max-w-xs lg:ml-auto truncate" title={b.cancellationReason}>
                            Lý do: {b.cancellationReason}
                          </div>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Actions */}
                  <div className="flex flex-wrap items-center gap-2">
                    {(b.status === 'PAID' || b.status === 'CONFIRMED') && (
                      <button
                        onClick={() => handleCheckIn(b, false)}
                        disabled={processingCheckIn}
                        className="flex items-center gap-1 rounded-xl bg-cyan-600 px-3 py-2 text-xs font-bold text-white hover:bg-cyan-500 transition shadow-sm disabled:opacity-50"
                        title="Xác nhận khách đã check-in lên tour"
                      >
                        <QrCode className="h-3.5 w-3.5" /> Check-in
                      </button>
                    )}

                    {b.status === 'DEPOSITED' && (
                      <button
                        onClick={() => {
                          const remAmt = (b.remainingAmount || (b.totalPrice - Math.round(b.totalPrice * 0.3))).toLocaleString('vi-VN');
                          if (window.confirm(`Xác nhận đã thu đủ 70% còn lại (${remAmt} đ) và Check-in cho khách ${b.contactName || b.userName}?`)) {
                            void handleCheckIn(b, true);
                          }
                        }}
                        disabled={processingCheckIn}
                        className="flex items-center gap-1 rounded-xl bg-amber-600 px-3 py-2 text-xs font-bold text-white hover:bg-amber-500 transition shadow-sm disabled:opacity-50"
                        title="Thu đủ 70% còn lại và Check-in khách lên tour"
                      >
                        <CheckCircle className="h-3.5 w-3.5" /> Thu 70% & Check-in
                      </button>
                    )}

                    {b.status === 'CHECKED_IN' && (
                      <button
                        onClick={() => handleUpdateStatus(b.id, 'COMPLETED')}
                        className="flex items-center gap-1 rounded-xl bg-emerald-600 px-3 py-2 text-xs font-bold text-white hover:bg-emerald-500 transition shadow-sm"
                        title="Xác nhận khách đã hoàn thành chuyến đi"
                      >
                        <Check className="h-3.5 w-3.5" /> Hoàn thành tour
                      </button>
                    )}

                    {b.status === 'CANCELLED' && getEffectivePaid(b) > 0 && (
                      <button
                        onClick={() => {
                          setSelectedRefundBooking(b);
                          setRefundPercent(100);
                          setRefundSuccessMsg(null);
                        }}
                        className="flex items-center gap-1.5 rounded-xl bg-rose-600 text-white px-3 py-2 text-xs font-bold hover:bg-rose-500 transition shadow-sm cursor-pointer"
                        title="Xử lý hoàn tiền cho khách"
                      >
                        <RefreshCw className="h-3.5 w-3.5" /> Xử Lý Hoàn Tiền
                      </button>
                    )}

                    {!['CANCELLED', 'CHECKED_IN', 'COMPLETED', 'REFUNDED'].includes(b.status) && (
                      <button
                        onClick={() => {
                          setCancelModalBooking(b);
                          setVendorCancelReason('');
                        }}
                        className="flex items-center gap-1 rounded-xl bg-slate-100 text-rose-600 px-3 py-2 text-xs font-bold hover:bg-rose-50 transition cursor-pointer"
                        title="Hủy đơn phía Đại lý (yêu cầu nhập lý do và gửi email khách hàng)"
                      >
                        <XCircle className="h-3.5 w-3.5" /> Hủy Đơn (Đại Lý)
                      </button>
                    )}
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* QR CODE CHECK-IN MODAL */}
      {showQrModal && (
        <div className="fixed inset-0 bg-slate-950/60 backdrop-blur-sm z-50 flex items-center justify-center p-3 sm:p-4">
          <div className="bg-white rounded-3xl p-5 sm:p-6 md:p-8 max-w-md w-full max-h-[90dvh] overflow-y-auto shadow-2xl space-y-6 animate-in fade-in zoom-in duration-200">
            <div className="flex items-center justify-between border-b border-slate-100 pb-4">
              <div className="flex items-center gap-2 text-slate-900 font-black text-lg">
                <QrCode className="h-6 w-6 text-emerald-600" /> Kiểm Tra Vé QR Check-in
              </div>
              <button
                onClick={() => setShowQrModal(false)}
                className="text-[#526071] hover:text-slate-700 text-lg font-bold"
              >
                ✕
              </button>
            </div>

            <form onSubmit={handleVerifyQrCode} className="space-y-4">
              <div>
                <label className="block text-xs font-bold text-slate-700 mb-1.5">
                  Nhập Mã Booking hoặc Quét Nội dung QR Code *
                </label>
                <input
                  type="text"
                  required
                  value={qrCodeInput}
                  onChange={(e) => setQrCodeInput(e.target.value)}
                  placeholder="VD: BK-A1B2C3D4 hoặc SMARTTRAVEL-E-TICKET|BK-..."
                  className="w-full rounded-xl border border-slate-300 px-4 py-3 text-sm font-mono font-bold focus:border-emerald-500 focus:outline-none uppercase"
                />
              </div>

              <button
                type="submit"
                className="w-full flex items-center justify-center gap-2 rounded-xl bg-emerald-600 py-3 text-sm font-bold text-white hover:bg-emerald-500 transition shadow-lg shadow-emerald-900/20"
              >
                <CheckCircle className="h-4 w-4" /> Xác Nhận Du Khách Check-in
              </button>
            </form>

            {/* Verification Alert Result */}
            {verificationResult && (
              <div
                className={`p-4 rounded-2xl border text-xs font-bold space-y-2 ${
                  verificationResult.success
                    ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                    : 'bg-rose-50 text-rose-800 border-rose-200'
                }`}
              >
                <div className="flex items-center gap-2 font-black text-sm">
                  {verificationResult.success ? (
                    <CheckCircle className="h-5 w-5 text-emerald-600" />
                  ) : (
                    <XCircle className="h-5 w-5 text-rose-600" />
                  )}
                  {verificationResult.success ? 'CHECK-IN THÀNH CÔNG' : 'XÁC NHẬN THẤT BẠI'}
                </div>
                <p>{verificationResult.message}</p>

                {verificationResult.booking && (
                  <div className="pt-2 border-t border-emerald-200/60 text-[11px] space-y-0.5 text-slate-700 font-semibold">
                    <p>Tour: <strong>{verificationResult.booking.tourTitle}</strong></p>
                    <p>Khách hàng: <strong>{verificationResult.booking.contactName} ({verificationResult.booking.contactPhone})</strong></p>
                  </div>
                )}

                {verificationResult.requiresDepositCollection && verificationResult.booking && (
                  <button
                    type="button"
                    disabled={processingCheckIn}
                    onClick={() => handleConfirmDepositAndCheckIn(verificationResult.booking!)}
                    className="mt-2 w-full flex items-center justify-center gap-1.5 rounded-xl bg-amber-600 py-2.5 text-xs font-bold text-white hover:bg-amber-500 transition shadow-sm disabled:opacity-50"
                  >
                    <CheckCircle className="h-4 w-4" /> Xác Nhận Đã Thu 70% & Check-in
                  </button>
                )}
              </div>
            )}
          </div>
        </div>
      )}

      {/* REFUND PROCESS MODAL */}
      {selectedRefundBooking && (
        <div className="fixed inset-0 bg-slate-950/60 backdrop-blur-sm z-50 flex items-center justify-center p-3 sm:p-4">
          <div className="bg-white rounded-3xl max-w-lg w-full max-h-[90dvh] overflow-y-auto p-5 sm:p-6 shadow-2xl space-y-5 animate-in fade-in zoom-in duration-200">
            <div className="flex items-center justify-between border-b border-slate-100 pb-3">
              <div className="flex items-center gap-2 font-black text-slate-900 text-lg">
                <RefreshCw className="h-5 w-5 text-rose-600" /> Quy Trình Xử Lý Hoàn Tiền
              </div>
              <button
                onClick={() => setSelectedRefundBooking(null)}
                className="text-[#526071] hover:text-slate-700 text-lg font-bold"
              >
                ✕
              </button>
            </div>

            <div className="bg-rose-50 p-4 rounded-2xl border border-rose-100 space-y-1.5 text-xs text-rose-900">
              <p className="font-extrabold text-sm text-rose-800">
                Đơn hàng: {selectedRefundBooking.bookingCode}
              </p>
              <p className="font-medium">
                Tour: <strong>{selectedRefundBooking.tourTitle}</strong>
              </p>
              <p className="font-medium">
                Khách hàng: <strong>{selectedRefundBooking.contactName || selectedRefundBooking.userName}</strong> ({selectedRefundBooking.contactPhone})
              </p>
              <p className="font-medium text-slate-700 pt-1">
                Tổng giá trị đơn ban đầu: <strong>{(selectedRefundBooking.totalPrice || 0).toLocaleString('vi-VN')} đ</strong>
              </p>
              <p className="font-extrabold text-base text-slate-900">
                Số tiền khách đã thực thanh toán:{' '}
                <span className="text-rose-600">{getEffectivePaid(selectedRefundBooking).toLocaleString('vi-VN')} đ</span>
              </p>
            </div>

            {/* Select Refund Percentage based on cancellation policy */}
            <div className="space-y-2">
              <label className="block text-xs font-extrabold text-slate-700">
                Chọn Chính Sách / Tỷ Lệ Hoàn Tiền (tính trên số tiền thực thu):
              </label>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                {[
                  { percent: 100, label: '100% (Trước >30d)', desc: 'Miễn phí hủy' },
                  { percent: 50, label: '50% (Trước 15-29d)', desc: 'Phạt 50%' },
                  { percent: 0, label: '0% (Trong 7d)', desc: 'Không hoàn tiền' },
                ].map((item) => (
                  <button
                    key={item.percent}
                    type="button"
                    onClick={() => setRefundPercent(item.percent)}
                    className={`p-3 rounded-2xl border text-center transition ${
                      refundPercent === item.percent
                        ? 'border-rose-600 bg-rose-50/50 text-rose-700 font-extrabold shadow-sm'
                        : 'border-slate-200 text-slate-600 font-medium hover:bg-slate-50'
                    }`}
                  >
                    <div className="text-xs font-black">{item.label}</div>
                    <div className="text-[10px] text-[#526071] mt-0.5">{item.desc}</div>
                  </button>
                ))}
              </div>
            </div>

            {/* Calculated Refund Amount */}
            <div className="bg-slate-50 border border-slate-200 text-[#0F172A] p-4 rounded-2xl flex items-center justify-between">
              <div>
                <span className="text-[11px] text-[#526071] uppercase font-bold tracking-wider">Số tiền hoàn trả du khách</span>
                <div className="text-2xl font-black text-emerald-700">
                  {Math.round((getEffectivePaid(selectedRefundBooking) * refundPercent) / 100).toLocaleString('vi-VN')} đ
                </div>
                <div className="text-[11px] text-amber-700 font-semibold mt-0.5">
                  Giữ lại trên sổ sách:{' '}
                  {(
                    getEffectivePaid(selectedRefundBooking) -
                    Math.round((getEffectivePaid(selectedRefundBooking) * refundPercent) / 100)
                  ).toLocaleString('vi-VN')}{' '}
                  đ
                </div>
              </div>
              <span className="bg-emerald-500/20 text-emerald-700 text-xs font-black px-3 py-1 rounded-xl">
                {refundPercent}% Thực thu
              </span>
            </div>

            {refundSuccessMsg ? (
              <div className="p-3 bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-bold rounded-2xl flex items-center gap-2">
                <CheckCircle className="h-5 w-5 text-emerald-600 flex-shrink-0" />
                {refundSuccessMsg}
              </div>
            ) : (
              <div className="flex items-center gap-3 pt-2">
                <button
                  type="button"
                  disabled={processingRefund}
                  onClick={() => setSelectedRefundBooking(null)}
                  className="w-1/3 py-3 rounded-2xl border border-slate-200 text-slate-600 font-bold text-xs hover:bg-slate-50 disabled:opacity-50"
                >
                  Hủy Bỏ
                </button>
                <button
                  type="button"
                  disabled={processingRefund}
                  onClick={handleProcessRefund}
                  className="w-2/3 py-3 rounded-2xl bg-rose-600 text-white font-extrabold text-xs shadow-lg shadow-rose-900/20 hover:bg-rose-500 transition disabled:opacity-50 cursor-pointer"
                >
                  {processingRefund ? 'Đang xử lý hoàn tiền...' : 'Xác Nhận Hoàn Tiền & Ghi Sổ Sách'}
                </button>
              </div>
            )}
          </div>
        </div>
      )}
      {/* VENDOR CANCELLATION REASON MODAL */}
      {cancelModalBooking && (
        <div className="fixed inset-0 bg-slate-950/60 backdrop-blur-sm z-50 flex items-center justify-center p-3 sm:p-4">
          <div className="bg-white rounded-3xl max-w-lg w-full max-h-[90dvh] overflow-y-auto p-5 sm:p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-slate-100 pb-3">
              <div className="flex items-center gap-2 font-black text-slate-900 text-lg">
                <XCircle className="h-5 w-5 text-rose-600" /> Hủy Đơn Phía Đại Lý
              </div>
              <button
                type="button"
                onClick={() => setCancelModalBooking(null)}
                className="text-[#526071] hover:text-slate-700 text-lg font-bold cursor-pointer"
              >
                ✕
              </button>
            </div>

            <div className="rounded-2xl bg-amber-50 border border-amber-200 p-3.5 text-xs text-amber-900 space-y-1">
              <p className="font-bold">
                Đơn hàng: <span className="font-mono">{cancelModalBooking.bookingCode}</span> — {cancelModalBooking.tourTitle}
              </p>
              <p>
                Khách hàng: <strong>{cancelModalBooking.contactName || cancelModalBooking.userName}</strong> ({cancelModalBooking.contactEmail})
              </p>
              <p className="text-[11px] pt-1 text-amber-800">
                • Khi Đại lý chủ động hủy đơn, hệ thống sẽ <strong>giữ nguyên bản ghi để đối soát</strong>, hoàn trả chỗ trống cho đợt khởi hành và gửi email thông báo kèm lý do (khách đã thanh toán đủ điều kiện <strong>hoàn 100%</strong>).
              </p>
            </div>

            <div className="space-y-2">
              <label className="block text-xs font-bold text-slate-700">Chọn nhanh lý do phổ biến:</label>
              <div className="flex flex-wrap gap-1.5">
                {[
                  'Đoàn chưa đủ số lượng khách tối thiểu để khởi hành',
                  'Điều kiện thời tiết xấu / thiên tai bất khả kháng',
                  'Thay đổi lịch khởi hành theo thỏa thuận với khách hàng',
                ].map((preset) => (
                  <button
                    key={preset}
                    type="button"
                    onClick={() => setVendorCancelReason(preset)}
                    className="px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-rose-50 hover:text-rose-700 text-[11px] font-semibold text-slate-700 border border-slate-200 transition cursor-pointer"
                  >
                    {preset}
                  </button>
                ))}
              </div>
            </div>

            <div>
              <label className="block text-xs font-bold text-slate-700 mb-1.5">
                Lý do hủy đơn gửi tới khách hàng *
              </label>
              <textarea
                rows={3}
                required
                value={vendorCancelReason}
                onChange={(e) => setVendorCancelReason(e.target.value)}
                placeholder="Nhập lý do cụ thể và hướng dẫn hỗ trợ đổi ngày / hoàn tiền 100%..."
                className="w-full rounded-xl border border-slate-300 p-3 text-xs focus:border-rose-500 focus:outline-none"
              />
            </div>

            <div className="flex items-center justify-end gap-2.5 pt-2 border-t border-slate-100">
              <button
                type="button"
                disabled={cancellingBooking}
                onClick={() => setCancelModalBooking(null)}
                className="px-4 py-2.5 rounded-xl border border-slate-200 text-xs font-bold text-slate-600 hover:bg-slate-50 cursor-pointer"
              >
                Đóng
              </button>
              <button
                type="button"
                disabled={cancellingBooking || !vendorCancelReason.trim()}
                onClick={handleConfirmVendorCancel}
                className="px-5 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-500 text-xs font-extrabold text-white shadow-md transition disabled:opacity-50 cursor-pointer"
              >
                {cancellingBooking ? 'Đang hủy & gửi email...' : 'Xác Nhận Hủy & Gửi Email Khách'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
