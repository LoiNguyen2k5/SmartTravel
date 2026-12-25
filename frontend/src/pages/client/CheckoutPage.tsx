import React, { useState, useEffect, useRef } from 'react';

import { useLocation, useNavigate } from 'react-router-dom';

import { bookingService } from '../../services/bookingService';


import { tourScheduleService } from '../../services/tourScheduleService';

import { Booking } from '../../types/booking';

import { PaymentQrModal } from '../../components/payment/PaymentQrModal';

import useAuth from '../../hooks/useAuth';

import { 

  CreditCard, 

  CheckCircle, 

  ShieldCheck, 

  QrCode, 

  ArrowLeft, 

  Building2, 

  Wallet, 

  Ticket,

  Sparkles,

  Package,

  Plane,
  Bus,
  Loader2

} from 'lucide-react';
import { getTourTransportInfo } from '../../utils/tourTransport';

import { formatCurrency } from '../../utils/formatters';

import { notificationService } from '../../services/notificationService';

import { voucherService } from '../../services/voucherService';

import { VoucherSelectorModal } from '../../components/booking/VoucherSelectorModal';
import { CheckoutVisaAddon } from '../../components/visa/CheckoutVisaAddon';





export const CheckoutPage: React.FC = () => {

  const location = useLocation();

  const navigate = useNavigate();

  const stateData = location.state || {};



  const tourId = stateData.tourId || 1;

  const tourTitle = stateData.tourTitle || 'TOUR ÂN THI ĐẠI HIỆP CỐC – PHƯỢNG HOÀNG CỔ TRẤN 5N4Đ';

  const tourCode = stateData.tourCode || 'TOUR-001';

  const adults = stateData.numberOfAdults || 1;

  const children = stateData.numberOfChildren || 0;

  const [currentVoucherCode, setCurrentVoucherCode] = useState<string>(stateData.voucherCode || '');

  const [currentDiscountAmount, setCurrentDiscountAmount] = useState<number>(stateData.discountAmount || 0);

  const [showVoucherModal, setShowVoucherModal] = useState<boolean>(false);

  const singleRoomRequired = Boolean(stateData.singleRoomRequired);

  const singleRoomCount = singleRoomRequired ? Math.max(1, Number(stateData.singleRoomCount || adults)) : 0;

  const singleRoomSurchargeAmount = Number(stateData.singleRoomSurchargeAmount || 0);

  const roomAllocation = stateData.roomAllocation || (adults === 1 ? 'Ghép phòng đôi tiêu chuẩn 2 người cùng giới tính' : `${Math.floor((adults + children) / 2)} Phòng đôi tiêu chuẩn (2 khách/phòng)`);

  const minParticipants = stateData.minParticipants || 10;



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



  // Form states synced with real registered user

  const [contactName, setContactName] = useState<string>(() => activeUser?.fullName || 'Nguyễn Bảo Lợi');

  const [contactEmail, setContactEmail] = useState<string>(() => activeUser?.email || 'nguyenbaoloicv@gmail.com');

  const [contactPhone, setContactPhone] = useState<string>(() => activeUser?.phone || '0941899554');



  const [hasVisaConfig, setHasVisaConfig] = useState(false);
  const [isVisaOptedIn, setIsVisaOptedIn] = useState(true);
  const [selfVisaCommitted, setSelfVisaCommitted] = useState(false);
  const [selfVisaError, setSelfVisaError] = useState(false);
  const [visaFeePerPerson, setVisaFeePerPerson] = useState<number>(0);
  const [consularFeePerPerson, setConsularFeePerPerson] = useState<number>(0);
  const [visaLeadDays, setVisaLeadDays] = useState<number>(10);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [activePendingBooking, setActivePendingBooking] = useState<Booking | null>(null);
  const activePendingSignatureRef = useRef<string>('');

  const [fetchedCategory, setFetchedCategory] = useState('TRONG_NUOC');

  const [fetchedVendorId, setFetchedVendorId] = useState<number | undefined>(stateData.vendorId);

  const [fetchedVendorName, setFetchedVendorName] = useState<string>(stateData.vendorName || 'NewTour Travel Company');
  const checkoutTransport = React.useMemo(
    () =>
      getTourTransportInfo({
        id: tourId,
        title: tourTitle,
        tourCode,
        category: fetchedCategory as any,
        requiresVisa: hasVisaConfig,
      }),
    [tourId, tourTitle, tourCode, fetchedCategory, hasVisaConfig]
  );



  useEffect(() => {

    // Sync user data

    const current = user || getStoredUser();

    if (current) {

      if (current.fullName) setContactName(current.fullName);

      if (current.email) setContactEmail(current.email);

      if (current.phone) setContactPhone(current.phone);

    }



    // Check visa requirements for this tour

    const checkVisaAndCategory = async () => {

      try {

        const { tourService } = await import('../../services/tourService');

        const tourRes = await tourService.getTourById(tourId);

        let category = 'TRONG_NUOC';

        if (tourRes && tourRes.data) {

           category = String(tourRes.data.category ?? 'TRONG_NUOC');

           setFetchedCategory(category);

           if (tourRes.data.vendorId) setFetchedVendorId(tourRes.data.vendorId);

           if (tourRes.data.vendorName) setFetchedVendorName(tourRes.data.vendorName);
           if (tourRes.data.requiresVisa) {
             setHasVisaConfig(true);
             setVisaFeePerPerson(Number(tourRes.data.visaFee || 0));
             setConsularFeePerPerson(Number(tourRes.data.consularFee || 0));
             setVisaLeadDays(Number(tourRes.data.visaProcessingDays || 7) + Number(tourRes.data.visaBufferDays || 3));
           } else {
             setHasVisaConfig(false);
           }

        }



        if (category === 'NUOC_NGOAI') {

          const { visaService } = await import('../../services/visaService');

          const reqs = await visaService.getRequirements(tourId);

          if (reqs && reqs.length > 0) {

            setHasVisaConfig(true);
            if (reqs[0]?.visaFee != null) setVisaFeePerPerson(Number(reqs[0].visaFee));
            if (reqs[0]?.consularFee != null) setConsularFeePerPerson(Number(reqs[0].consularFee));
            if (reqs[0]?.processingDays != null) setVisaLeadDays(Number(reqs[0].processingDays) + Number(reqs[0].bufferDays ?? 3));

          }

        }

      } catch (err) {

        console.log('Error fetching tour info', err);

      }

    };

    checkVisaAndCategory();

  }, [user, tourId]);

  const [note, setNote] = useState('');

  const [paymentOption, setPaymentOption] = useState<'FULL' | 'DEPOSIT'>('FULL');

  const [paymentMethod, setPaymentMethod] = useState<'BANK' | 'MOMO' | 'VNPAY'>('BANK');

  

  const [paymentBooking, setPaymentBooking] = useState<Booking | null>(null);

  const [createdBooking, setCreatedBooking] = useState<Booking | null>(null);



  // Price calculations

  const adultPrice = stateData.adultPrice || stateData.price || 5000;

  const childPrice = stateData.childPrice || adultPrice;

  const subtotal = (adultPrice * adults) + (childPrice * children) + singleRoomSurchargeAmount;

  const totalGuestsCount = (adults || 1) + (children || 0);
  const visaServiceFeeTotal = (hasVisaConfig && isVisaOptedIn) ? (visaFeePerPerson * totalGuestsCount) : 0;
  const totalAfterDiscount = Math.max(0, subtotal - currentDiscountAmount) + visaServiceFeeTotal;

  const finalPayAmount = paymentOption === 'DEPOSIT' ? Math.round(totalAfterDiscount * 0.3) : totalAfterDiscount;



  const handleApplyVoucherOnCheckout = async (code: string) => {

    try {

      const res = await voucherService.validateVoucher(code, subtotal);

      if (res.data) {

        setCurrentVoucherCode(code);

        setCurrentDiscountAmount(res.data.discountAmount);

      }

    } catch (err: any) {

      alert(err?.response?.data?.message || 'Mã giảm giá không hợp lệ hoặc chưa đủ điều kiện áp dụng');

    }

  };



  const seatsDeductedRef = useRef(false);



  const deductSeatsIfPending = () => {
    if (seatsDeductedRef.current) return;
    seatsDeductedRef.current = true;
    try {
      if (tourId) {
        // Backend createBooking đã tự động tăng bookedCount trên TourSchedule trong cùng Transaction;
        // chỉ đồng bộ lại cache lịch khởi hành từ máy chủ để tránh cộng đúp số chỗ.
        void tourScheduleService.fetchSchedulesForTour(tourId);
      }
    } catch (e) {
      console.error('Error syncing schedule seats:', e);
    }
  };



  const getNormalizedDepartureDate = () => {

    const defaultFutureDate = new Date(Date.now() + 7 * 86400000).toISOString().split('T')[0];

    const rawDate = stateData.departureDate || defaultFutureDate;

    if (rawDate.includes('-')) {

      const parts = rawDate.split('-');

      if (parts[0].length === 2 && parts[2].length === 4) {

        return `${parts[2]}-${parts[1]}-${parts[0]}`;

      }

    } else if (rawDate.includes('/')) {

      const parts = rawDate.split('/');

      if (parts[0].length === 2 && parts[2].length === 4) {

        return `${parts[2]}-${parts[1]}-${parts[0]}`;

      }

    }

    return rawDate;

  };



  const validateBeforeSubmit = (): boolean => {
    if (!contactName.trim() || !contactEmail.trim() || !contactPhone.trim()) {
      alert('Vui lòng điền đầy đủ thông tin người liên hệ');
      return false;
    }
    if (hasVisaConfig && !isVisaOptedIn && !selfVisaCommitted) {
      setSelfVisaError(true);
      alert('Vui lòng tích chọn cam kết tự túc Visa trước khi tiếp tục đặt tour.');
      return false;
    }
    setSelfVisaError(false);
    return true;
  };

  const ensurePendingBookingOnServer = async (): Promise<Booking> => {
    const chosenDate = getNormalizedDepartureDate();
    const chosenPaymentMethod = paymentMethod === 'BANK' ? 'BANK_TRANSFER' : paymentMethod;
    const optedInVisa = hasVisaConfig && isVisaOptedIn;

    const currentSignature = JSON.stringify({
      tourId,
      scheduleId: stateData.scheduleId || null,
      chosenDate,
      adults,
      children,
      currentVoucherCode,
      paymentOption,
      chosenPaymentMethod,
      optedInVisa,
      contactName: contactName.trim(),
      contactEmail: contactEmail.trim(),
      contactPhone: contactPhone.trim(),
      note: note.trim(),
      singleRoomRequired,
      singleRoomCount,
      singleRoomSurchargeAmount,
    });

    if (
      activePendingBooking &&
      activePendingBooking.status === 'PENDING' &&
      activePendingSignatureRef.current === currentSignature
    ) {
      return activePendingBooking;
    }

    const code =
      activePendingBooking?.bookingCode ||
      `BK${Math.random().toString(36).substring(2, 8).toUpperCase()}`;

    const res = await bookingService.createBooking({
      tourId: tourId,
      tourScheduleId: stateData.scheduleId || undefined,
      numberOfAdults: adults,
      numberOfChildren: children,
      voucherCode: currentVoucherCode || undefined,
      contactName: contactName.trim(),
      contactEmail: contactEmail.trim(),
      contactPhone: contactPhone.trim(),
      note: (paymentOption === 'DEPOSIT' ? '[DAT_COC_30%] ' : '') + (note.trim() || ''),
      paymentMethod: chosenPaymentMethod,
      departureDate: chosenDate,
      bookingCode: code,
      status: 'PENDING',
      isDeposit: paymentOption === 'DEPOSIT',
      singleRoomSurcharge: singleRoomRequired,
      singleRoomCount: singleRoomCount,
      roomAllocation: roomAllocation,
      visaOptIn: optedInVisa,
    });

    if (!res?.data) {
      throw new Error(res?.message || 'Máy chủ không trả về thông tin đơn đặt tour.');
    }

    setActivePendingBooking(res.data);
    activePendingSignatureRef.current = currentSignature;
    return res.data;
  };

  const handleSavePendingBooking = async () => {
    if (submittingRef.current) return;
    if (!validateBeforeSubmit()) return;

    submittingRef.current = true;
    setIsSubmitting(true);
    try {
      await ensurePendingBookingOnServer();
      deductSeatsIfPending();

      notificationService.addNotification({
        title: 'Đơn hàng chờ thanh toán',
        message: `Đơn hàng đặt tour "${tourTitle}" của bạn đang chờ thanh toán. Vui lòng hoàn tất thanh toán để giữ chỗ!`,
        type: 'BOOKING'
      }, contactEmail);

      if (hasVisaConfig && isVisaOptedIn) {
        notificationService.addNotification({
          title: '⚠️ Bắt buộc: Nộp hồ sơ Visa',
          message: `Đơn đặt tour "${tourTitle}" có đăng ký ủy quyền dịch vụ Visa. Vui lòng vào Lịch sử đặt tour để tải lên giấy tờ hồ sơ Visa càng sớm càng tốt!`,
          type: 'SYSTEM'
        }, contactEmail);
      }

      alert('Đã lưu thông tin! Đơn đặt tour của bạn đã được thêm vào Lịch sử (Chờ thanh toán).');
      navigate('/my-bookings');
    } catch (err: any) {
      console.error('Lỗi tạo đơn đặt tour chờ thanh toán:', err);
      alert(err?.response?.data?.message || err?.message || 'Không thể tạo đơn đặt tour lúc này. Vui lòng kiểm tra đăng nhập hoặc thử lại.');
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  };

  const handleInitiatePayment = async () => {
    if (submittingRef.current) return;
    if (!validateBeforeSubmit()) return;

    submittingRef.current = true;
    setIsSubmitting(true);
    try {
      const serverBooking = await ensurePendingBookingOnServer();
      deductSeatsIfPending();

      // Mục 5: Nếu chọn cổng VNPay / Thẻ quốc tế và Backend đã cấu hình VNPay Sandbox thật (không phải DEMO1234)
      // thì chuyển hướng sang Hosted Checkout của VNPay đúng chuẩn PCI-DSS; ngược lại mở chế độ mô phỏng Sandbox đồ án
      if (paymentMethod === 'VNPAY' && serverBooking.id) {
        try {
          const [{ paymentService }, { PaymentMethod }] = await Promise.all([
            import('../../services/paymentService'),
            import('../../types/payment'),
          ]);
          const vnRes = await paymentService.createVNPayPayment({
            bookingId: serverBooking.id,
            paymentMethod: PaymentMethod.VNPAY,
          });
          const payUrl = vnRes?.data?.paymentUrl;
          if (payUrl && !payUrl.includes('vnp_TmnCode=DEMO1234')) {
            window.location.href = payUrl;
            return;
          }
        } catch (vnpErr) {
          console.warn('VNPay Hosted Checkout chưa kích hoạt mã TMN thật, sử dụng chế độ Sandbox mô phỏng:', vnpErr);
        }
      }

      setPaymentBooking(serverBooking);
    } catch (err: any) {
      console.error('Lỗi khởi tạo đơn thanh toán:', err);
      alert(err?.response?.data?.message || err?.message || 'Không thể khởi tạo đơn thanh toán. Vui lòng kiểm tra lại thông tin và thử lại.');
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  };

  const handlePaymentSuccess = (booking: Booking) => {
    const isDep = booking.isDeposit || paymentOption === 'DEPOSIT';
    const finalBooking: Booking = {
      ...booking,
      status: isDep ? 'DEPOSITED' : 'PAID',
      isDeposit: isDep,
      totalPrice: booking.totalPrice ?? totalAfterDiscount,
      depositAmount: booking.depositAmount ?? (isDep ? finalPayAmount : undefined),
      remainingAmount: booking.remainingAmount ?? (isDep ? (totalAfterDiscount - finalPayAmount) : 0),
      vendorId: booking.vendorId || fetchedVendorId || 2,
      vendorName: booking.vendorName || fetchedVendorName || 'NewTour Travel Company',
      visaOptIn: hasVisaConfig && isVisaOptedIn,
    };

    deductSeatsIfPending();
    setActivePendingBooking(null);
    activePendingSignatureRef.current = '';
    setCreatedBooking(finalBooking);
    setPaymentBooking(null);

    const notiTitle = isDep
      ? '🎉 Đặt cọc giữ chỗ 30% thành công'
      : '🎉 Thanh toán thành công';
    const notiMsg = isDep
      ? `Đơn hàng đặt tour "${tourTitle}" đã đặt cọc giữ chỗ 30% thành công. Vui lòng hoàn tất 70% còn lại trước ngày khởi hành!`
      : `Đơn hàng đặt tour "${tourTitle}" đã được thanh toán thành công. Cảm ơn quý khách!`;

    notificationService.addNotification({
      title: notiTitle,
      message: notiMsg,
      type: 'BOOKING'
    }, contactEmail);

    if (hasVisaConfig && isVisaOptedIn) {
      notificationService.addNotification({
        title: '⚠️ Bắt buộc: Nộp hồ sơ Visa',
        message: `Đơn đặt tour "${tourTitle}" có đăng ký ủy quyền dịch vụ Visa. Vui lòng vào Lịch sử đặt tour để nộp hồ sơ Visa càng sớm càng tốt!`,
        type: 'SYSTEM'
      }, contactEmail);
    }
  };



  return (

    <div className="bg-[#FAF8F5] text-[#0F172A] min-h-screen pt-8 sm:pt-10 pb-20 px-4 sm:px-6 lg:px-8 relative overflow-hidden font-sans">

      {/* Ambient Deep Space Radial Glows */}

      

      

      



      <div className="relative z-10 max-w-5xl mx-auto space-y-8">

        

        {/* Header navigation */}

        <div className="flex items-center gap-3.5 mb-2">

          <button 

            onClick={() => navigate(-1)} 

            className="p-2.5 rounded-xl bg-[#FAF8F5] border border-[#E6E1DA] text-[#475569] hover:text-[#0F172A] hover:bg-[#F4F1EC] transition shadow-sm cursor-pointer"

            title="Quay lại"

          >

            <ArrowLeft className="h-5 w-5" />

          </button>

          <div>

            <h1 className="text-2xl sm:text-3xl font-black text-[#0F172A] tracking-tight">Xác Nhận & Thanh Toán Đặt Tour</h1>

            <p className="text-xs sm:text-sm text-[#526071] mt-1">Tích hợp thanh toán trực tuyến quét mã VietQR & Ví MoMo chuyển khoản tức thời</p>

          </div>

        </div>



        {createdBooking ? (

          /* SUCCESS E-TICKET CONFIRMATION SCREEN */

          <div className="bg-white backdrop-blur-2xl rounded-3xl border border-[#CBD5E1] shadow-float p-5 sm:p-8 max-w-2xl mx-auto text-center space-y-6 animate-in fade-in text-[#0F172A]">

            <div className="h-16 w-16 bg-emerald-500/20 text-emerald-700 border border-emerald-500/30 rounded-full flex items-center justify-center mx-auto shadow-[0_0_20px_rgba(16,185,129,0.3)]">

              <CheckCircle className="h-10 w-10" />

            </div>



            <div className="space-y-1">

              <span className="text-xs font-bold text-emerald-700 uppercase tracking-widest">Thanh toán & Đặt tour thành công</span>

              <h2 className="text-2xl font-black text-[#0F172A]">Vé Điện Tử (E-Ticket) SmartTravel</h2>

              <p className="text-xs text-[#526071]">Mã đơn hàng: <strong className="text-[#0D9488] font-mono">{createdBooking.bookingCode}</strong></p>

            </div>



            {/* QR Code Container */}

            <div className="bg-[#FAF8F5] p-6 rounded-2xl border border-[#E6E1DA] inline-block mx-auto space-y-3">

              <img 

                src={createdBooking.qrCodeUrl} 

                alt="E-Ticket QR Code" 

                className="h-48 w-48 mx-auto rounded-xl border border-[#CBD5E1] shadow-md bg-white p-2"

              />

              <div className="text-[11px] text-[#526071] font-semibold flex items-center justify-center gap-1">

                <QrCode className="h-4 w-4 text-[#0D9488]" /> Quét mã QR tại quầy làm thủ tục tour

              </div>

            </div>



            {/* Booking Specs */}

            <div className="bg-[#FAF8F5] p-4 sm:p-5 rounded-2xl text-left text-xs space-y-2.5 border border-[#E6E1DA]">

              <div className="flex justify-between gap-4 border-b border-[#E6E1DA] pb-2">

                <span className="text-[#526071] shrink-0">Tên Tour:</span>

                <span className="font-bold text-[#0F172A] text-right">{createdBooking.tourTitle || tourTitle}</span>

              </div>

              <div className="flex justify-between gap-4 border-b border-[#E6E1DA] pb-2">

                <span className="text-[#526071] shrink-0">Đơn vị tổ chức (Vendor):</span>

                <span className="font-bold text-[#0D9488] flex items-center justify-end gap-1 text-right">

                  <Building2 className="h-3.5 w-3.5 shrink-0" />

                  {createdBooking.vendorName || fetchedVendorName || 'NewTour Travel Company'}

                </span>

              </div>

              <div className="flex justify-between gap-4 border-b border-[#E6E1DA] pb-2">

                <span className="text-[#526071] shrink-0">Người liên hệ:</span>

                <span className="font-semibold text-[#0F172A] text-right">{createdBooking.contactName} ({createdBooking.contactPhone})</span>

              </div>

              <div className="flex justify-between gap-4 border-b border-[#E6E1DA] pb-2">

                <span className="text-[#526071] shrink-0">Số lượng khách:</span>

                <span className="font-semibold text-[#0F172A] text-right">{createdBooking.numberOfAdults} Người lớn {createdBooking.numberOfChildren ? `, ${createdBooking.numberOfChildren} Trẻ em` : ''}</span>

              </div>

              <div className="flex justify-between gap-4 border-b border-[#E6E1DA] pb-2">

                <span className="text-[#526071] shrink-0">Tiêu chuẩn phòng:</span>

                <span className="font-bold text-emerald-700 text-right">{roomAllocation}</span>

              </div>

              <div className="flex justify-between gap-4 pt-1 text-sm font-black text-[#0F172A]">

                <span>Tổng giá trị tour đã thanh toán:</span>

                <span className="text-[#D95D39] text-right shrink-0">{formatCurrency(createdBooking.totalPrice || finalPayAmount)}</span>

              </div>

            </div>



            <div className="flex flex-col sm:flex-row gap-3 sm:gap-4">

              <button

                onClick={() => navigate('/my-bookings')}

                className="flex-1 rounded-xl bg-gradient-to-r from-sky-500 to-cyan-500 hover:from-sky-400 hover:to-cyan-400 text-white py-3 text-xs font-bold transition shadow-[0_0_20px_rgba(14,165,233,0.35)]"

              >

                Xem Lịch Sử Đơn Hàng

              </button>

              <button

                onClick={() => navigate('/tours')}

                className="flex-1 rounded-xl border border-[#CBD5E1] text-[#475569] py-3 text-xs font-bold hover:bg-[#F4F1EC] hover:text-[#0F172A] transition"

              >

                Khám Phá Tour Khác

              </button>

            </div>

          </div>

        ) : (

          /* CHECKOUT FORM & SUMMARY */

          <form onSubmit={(e) => e.preventDefault()} className="grid grid-cols-1 lg:grid-cols-3 gap-8">

            

            {/* Left Form Fields */}

            <div className="lg:col-span-2 space-y-6">

              

              {/* Contact Information Box */}

              <div className="bg-white backdrop-blur-xl p-6 sm:p-7 rounded-3xl border border-[#E6E1DA] shadow-card space-y-4">

                <h3 className="font-black text-[#0F172A] text-base border-b border-[#E6E1DA] pb-3 flex items-center gap-2">

                  <span className="h-6 w-6 rounded-lg bg-sky-500/20 text-[#0D9488] flex items-center justify-center text-xs font-black border border-sky-500/30">1</span>

                  Thông tin người đặt tour

                </h3>



                <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">

                  <div className="space-y-1.5">

                    <label className="font-bold text-[#475569]">Họ và tên người đại diện *</label>

                    <input

                      type="text"

                      required

                      value={contactName}

                      onChange={(e) => setContactName(e.target.value)}

                      placeholder="Nguyễn Bảo Lợi"

                      className="w-full rounded-xl border border-[#E6E1DA] px-3.5 py-2.5 bg-[#FAF8F5] text-[#0F172A] placeholder-slate-400 focus:border-cyan-400 focus:bg-[#F4F1EC] focus:outline-none font-medium transition"

                    />

                  </div>



                  <div className="space-y-1.5">

                    <label className="font-bold text-[#475569]">Số điện thoại liên hệ *</label>

                    <input

                      type="tel"

                      required

                      value={contactPhone}

                      onChange={(e) => setContactPhone(e.target.value)}

                      placeholder="0988 776 655"

                      className="w-full rounded-xl border border-[#E6E1DA] px-3.5 py-2.5 bg-[#FAF8F5] text-[#0F172A] placeholder-slate-400 focus:border-cyan-400 focus:bg-[#F4F1EC] focus:outline-none font-medium transition"

                    />

                  </div>



                  <div className="space-y-1.5 md:col-span-2">

                    <label className="font-bold text-[#475569]">Email nhận vé điện tử (E-Ticket) *</label>

                    <input

                      type="email"

                      required

                      value={contactEmail}

                      onChange={(e) => setContactEmail(e.target.value)}

                      placeholder={activeUser?.email || "nguyenbaoloicv@gmail.com"}

                      className="w-full rounded-xl border border-[#E6E1DA] px-3.5 py-2.5 bg-[#FAF8F5] text-[#0F172A] placeholder-slate-400 focus:border-cyan-400 focus:bg-[#F4F1EC] focus:outline-none font-medium transition"

                    />

                  </div>



                  <div className="space-y-1.5 md:col-span-2">

                    <label className="font-bold text-[#475569]">Ghi chú đặc biệt (Tùy chọn)</label>

                    <textarea

                      rows={2}

                      value={note}

                      onChange={(e) => setNote(e.target.value)}

                      placeholder="Ví dụ: Đặt chỗ cho chuyến trải nghiệm gia đình..."

                      className="w-full rounded-xl border border-[#E6E1DA] px-3.5 py-2.5 bg-[#FAF8F5] text-[#0F172A] placeholder-slate-400 focus:border-cyan-400 focus:bg-[#F4F1EC] focus:outline-none font-medium transition"

                    />

                  </div>

                </div>

              </div>



              {/* Room Allocation & Accommodation Box */}

              <div className="bg-white backdrop-blur-xl p-6 sm:p-7 rounded-3xl border border-[#E6E1DA] shadow-card space-y-4">

                <div className="flex items-center justify-between border-b border-[#E6E1DA] pb-3">

                  <h3 className="font-black text-[#0F172A] text-base flex items-center gap-2">

                    <span className="h-6 w-6 rounded-lg bg-sky-500/20 text-[#0D9488] flex items-center justify-center text-xs font-black border border-sky-500/30">2</span>

                    Tiêu chuẩn lưu trú & Phân bổ phòng

                  </h3>

                  <span className="text-[11px] font-bold text-[#0D9488] bg-cyan-500/10 px-2.5 py-1 rounded-full border border-cyan-500/30">

                    Tiêu chuẩn 02 khách/phòng

                  </span>

                </div>



                <div className="space-y-3 text-xs">

                  <div className="p-4 rounded-2xl bg-[#FAF8F5] border border-[#E6E1DA] space-y-2">

                    <div className="flex items-center justify-between">

                      <span className="font-bold text-[#526071] text-[11px] uppercase tracking-wider">Phân bổ phòng dự kiến:</span>

                      {singleRoomRequired && (

                        <span className="text-[10px] font-black text-amber-800 bg-amber-500/15 px-2 py-0.5 rounded border border-amber-500/30">

                          Phòng đơn riêng biệt

                        </span>

                      )}

                    </div>

                    <div className="text-sm font-extrabold text-[#0F172A] flex items-center gap-2">

                      🏨 {roomAllocation}

                    </div>

                    <p className="text-[11px] text-[#526071] leading-relaxed pt-1.5 border-t border-[#E6E1DA]">

                      {singleRoomRequired

                        ? `✓ Đã tính phụ thu phòng đơn riêng biệt: +${formatCurrency(singleRoomSurchargeAmount)}. Khách hàng được bố trí phòng 1 người riêng tư tiêu chuẩn 3-4 sao.`

                        : `ℹ️ Tiêu chuẩn tour 02 người/phòng (Twin 2 giường đơn hoặc Double 1 giường đôi). Nếu đi 1 mình, quý khách được ghép cùng đoàn.`}

                    </p>

                  </div>



                  <div className="flex items-center gap-2 text-[11px] text-emerald-700 bg-emerald-500/10 border border-emerald-500/25 p-3 rounded-xl">

                    <ShieldCheck className="h-4 w-4 text-emerald-700 flex-shrink-0" />

                    <span>Đoàn cam kết tối thiểu <strong>{minParticipants} khách</strong>. Nếu không đủ đoàn trước ngày đi, hoàn tiền 100%.</span>

                  </div>

                </div>

              </div>



              <CheckoutVisaAddon
                hasVisaConfig={hasVisaConfig}
                isOptedIn={isVisaOptedIn}
                onToggleOptIn={(val) => {
                  setIsVisaOptedIn(val);
                  if (val) setSelfVisaError(false);
                }}
                selfVisaCommitted={selfVisaCommitted}
                onToggleSelfVisaCommitted={(val) => {
                  setSelfVisaCommitted(val);
                  if (val) setSelfVisaError(false);
                }}
                selfVisaError={selfVisaError}
                visaFeePerPerson={visaFeePerPerson}
                consularFeePerPerson={consularFeePerPerson}
                totalGuests={totalGuestsCount}
                visaDeadlineText={(() => {
                  const norm = getNormalizedDepartureDate();
                  const d = new Date(norm);
                  if (isNaN(d.getTime())) return null;
                  d.setDate(d.getDate() - visaLeadDays);
                  return d.toLocaleDateString('vi-VN');
                })()}
              />



              {/* Payment Option & Method Box */}

              <div className="bg-white backdrop-blur-xl p-6 sm:p-7 rounded-3xl border border-[#E6E1DA] shadow-card space-y-6">

                

                {/* Deposit Option Choice */}

                <div className="space-y-3">

                  <h3 className="font-black text-[#0F172A] text-base border-b border-[#E6E1DA] pb-3 flex items-center gap-2">

                    <span className="h-6 w-6 rounded-lg bg-sky-500/20 text-[#0D9488] flex items-center justify-center text-xs font-black border border-sky-500/30">3</span>

                    Tùy chọn thanh toán

                  </h3>



                  <div className="grid grid-cols-1 md:grid-cols-2 gap-4">

                    <div

                      onClick={() => setPaymentOption('FULL')}

                      className={`p-4 rounded-2xl border-2 cursor-pointer transition ${

                        paymentOption === 'FULL'

                          ? 'border-cyan-500 bg-cyan-500/15 shadow-[0_0_20px_rgba(34,211,238,0.15)]'

                          : 'border-[#E6E1DA] bg-[#FAF8F5] hover:bg-[#FAF8F5] hover:border-[#CBD5E1]'

                      }`}

                    >

                      <div className="flex items-center justify-between font-bold text-xs text-[#0F172A]">

                        <span>Thanh toán 100% trọn gói</span>

                        <input type="radio" checked={paymentOption === 'FULL'} readOnly className="accent-cyan-400" />

                      </div>

                      <p className="text-[11px] text-[#526071] mt-1">Thanh toán trọn gói và nhận ngay vé điện tử.</p>

                      <div className="text-sm font-black text-[#D95D39] mt-2">{formatCurrency(totalAfterDiscount)}</div>

                    </div>



                    <div

                      onClick={() => setPaymentOption('DEPOSIT')}

                      className={`p-4 rounded-2xl border-2 cursor-pointer transition ${

                        paymentOption === 'DEPOSIT'

                          ? 'border-cyan-500 bg-cyan-500/15 shadow-[0_0_20px_rgba(34,211,238,0.15)]'

                          : 'border-[#E6E1DA] bg-[#FAF8F5] hover:bg-[#FAF8F5] hover:border-[#CBD5E1]'

                      }`}

                    >

                      <div className="flex items-center justify-between font-bold text-xs text-[#0F172A]">

                        <span>Đặt cọc 30% giữ chỗ</span>

                        <input type="radio" checked={paymentOption === 'DEPOSIT'} readOnly className="accent-cyan-400" />

                      </div>

                      <p className="text-[11px] text-[#526071] mt-1">Đặt cọc giữ chỗ trước chuyến đi.</p>

                      <div className="text-sm font-black text-[#0D9488] mt-2">{formatCurrency(Math.round(totalAfterDiscount * 0.3))}</div>

                    </div>

                  </div>

                </div>



                {/* Gateway Methods Choice */}

                <div className="space-y-3 pt-4 border-t border-[#E6E1DA]">

                  <h4 className="font-bold text-xs text-[#475569] uppercase tracking-wider">Phương thức thanh toán</h4>



                  <div className="space-y-2.5">

                    {[

                      { 

                        id: 'BANK', 

                        name: 'Quét mã VietQR — MBBank (Chuyển khoản 24/7)', 

                        icon: Building2, 

                        color: 'bg-emerald-600', 

                        sub: 'Quét mã QR bằng mọi App Ngân hàng (MBBank, VCB, Agribank, TCB...) - Tự động điền tiền và nội dung SePay' 

                      },

                      { 

                        id: 'MOMO', 

                        name: 'Ví điện tử MoMo (Quét QR MoMo)', 

                        icon: Wallet, 

                        color: 'bg-pink-600', 

                        sub: 'Quét mã QR qua ứng dụng MoMo thanh toán tức thì' 

                      },

                      { 

                        id: 'VNPAY', 

                        name: 'Cổng Thanh Toán VNPay / Thẻ Quốc Tế (Sandbox)', 

                        icon: CreditCard, 

                        color: 'bg-red-600', 

                        sub: 'Hỗ trợ Visa / MasterCard / JCB — Chuyển hướng Hosted Checkout VNPay hoặc mô phỏng 3D-Secure OTP (Sandbox)' 

                      },

                    ].map((m) => {

                      const IconComp = m.icon;

                      const isSelected = paymentMethod === m.id;

                      return (

                        <div

                          key={m.id}

                          onClick={() => {

                            setPaymentMethod(m.id as any);

                          }}

                          className={`flex items-center justify-between p-4 rounded-2xl border-2 cursor-pointer transition ${

                            isSelected

                              ? 'border-emerald-500 bg-emerald-500/15 shadow-[0_0_20px_rgba(16,185,129,0.15)]'

                              : 'border-[#E6E1DA] bg-[#FAF8F5] hover:bg-[#FAF8F5] hover:border-[#CBD5E1]'

                          }`}

                        >

                          <div className="flex items-center gap-3.5">

                            <div className={`h-10 w-12 rounded-xl ${m.color} text-white font-extrabold text-[10px] flex items-center justify-center gap-1 shadow-md shrink-0`}>

                              <IconComp className="h-5 w-5" />

                            </div>

                            <div>

                              <div className="font-bold text-xs text-[#0F172A]">{m.name}</div>

                              <div className="text-[11px] text-[#526071] leading-tight mt-0.5">{m.sub}</div>

                            </div>

                          </div>

                          <input type="radio" checked={isSelected} readOnly className="accent-emerald-400" />

                        </div>

                      );

                    })}

                  </div>

                </div>

              </div>

            </div>



            {/* Right Summary Sidebar */}

            <aside className="lg:col-span-1 space-y-6">

              <div className="bg-white backdrop-blur-xl p-5 sm:p-7 rounded-3xl border border-[#E6E1DA] shadow-card space-y-4 lg:sticky lg:top-24 lg:max-h-[calc(100dvh-7rem)] lg:overflow-y-auto">

                <h3 className="font-black text-[#0F172A] text-base border-b border-[#E6E1DA] pb-3">Tóm tắt đơn đặt tour</h3>



                <div className="space-y-2 text-xs">

                  <div className="font-extrabold text-[#0F172A] text-sm line-clamp-2 leading-snug">

                    {tourTitle}

                  </div>

                  <div className="text-[#526071] font-medium flex items-center gap-1">

                    <span>📅 Khởi hành: <strong className="text-[#0D9488]">{stateData.departureDate || '15-09-2026'}</strong></span>

                  </div>

                  <div className="text-[#526071] font-medium flex items-center gap-1.5 pt-0.5">

                    <Building2 className="h-3.5 w-3.5 text-[#0D9488] flex-shrink-0" />

                    <span>Đơn vị tổ chức: <strong className="text-[#0B3B49] font-bold">{fetchedVendorName || 'NewTour Travel Company'}</strong></span>

                  </div>

                  {/* Group Flight / Transport Summary in Checkout Sidebar */}
                  <div className="mt-2 rounded-xl bg-teal-500/10 border border-teal-500/25 p-3 space-y-1.5 text-[11px]">
                    <div className="font-extrabold text-[#0B3B49] flex items-center justify-between gap-2">
                      <span className="flex items-center gap-1.5">
                        {checkoutTransport.mode === 'FLIGHT' ? <Plane className="h-3.5 w-3.5 text-[#0D9488]" /> : <Bus className="h-3.5 w-3.5 text-[#0D9488]" />}
                        {checkoutTransport.badgeLabel} ({checkoutTransport.fromCode} ⇄ {checkoutTransport.toCode})
                      </span>
                      <span className="text-[10px] font-bold text-[#0B3B49]">
                        {checkoutTransport.outbound.code}/{checkoutTransport.inbound.code}
                      </span>
                    </div>
                    <div className="text-[10px] text-[#475569]">
                      • <strong>Hãng & Hành lý:</strong> {checkoutTransport.carrier} ({checkoutTransport.baggageSummary})
                    </div>
                    <div className="text-[10px] text-[#0B3B49]">
                      • <strong>Điểm tập trung:</strong> {checkoutTransport.meetingPoint}
                    </div>
                    <div className="text-[10px] text-amber-800">
                      • {checkoutTransport.idDocumentNotice}
                    </div>
                  </div>

                </div>



                <div className="space-y-2 text-xs text-[#526071] pt-3 border-t border-[#E6E1DA]">

                  <div className="flex justify-between">

                    <span>Người lớn ({adults} x {formatCurrency(adultPrice)}):</span>

                    <span className="font-semibold text-[#0F172A]">{formatCurrency(adultPrice * adults)}</span>

                  </div>

                  {children > 0 && (

                    <div className="flex justify-between">

                      <span>Trẻ em ({children} x {formatCurrency(childPrice)}):</span>

                      <span className="font-semibold text-[#0F172A]">{formatCurrency(childPrice * children)}</span>

                    </div>

                  )}

                  {singleRoomRequired && singleRoomSurchargeAmount > 0 && (

                    <div className="flex justify-between text-amber-700 font-semibold">

                      <span>Phụ thu phòng đơn ({singleRoomCount} phòng):</span>

                      <span>+{formatCurrency(singleRoomSurchargeAmount)}</span>

                    </div>

                  )}

                  {/* Voucher display & selection */}

                  <div className="pt-2 border-t border-[#E6E1DA] space-y-1">

                    <div className="flex items-center justify-between">

                      <span className="text-[#475569] font-medium flex items-center gap-1">

                        <Ticket className="h-3.5 w-3.5 text-[#0D9488]" /> Mã khuyến mãi:

                      </span>

                      <button

                        type="button"

                        onClick={() => setShowVoucherModal(true)}

                        className="text-[11px] text-[#0D9488] hover:text-[#0D9488] font-bold transition flex items-center gap-1 cursor-pointer"

                      >

                        <Sparkles className="h-3 w-3" />

                        <span>{currentVoucherCode ? 'Đổi mã' : 'Chọn mã ưu đãi'}</span>

                      </button>

                    </div>

                    {currentDiscountAmount > 0 && (

                      <div className="flex justify-between text-emerald-700 font-bold">

                        <span>Đã giảm ({currentVoucherCode}):</span>

                        <span>-{formatCurrency(currentDiscountAmount)}</span>

                      </div>

                    )}

                  </div>

                  {visaServiceFeeTotal > 0 && (
                    <div className="flex justify-between pt-2 text-xs font-bold text-[#0B3B49]">
                      <span>Phí dịch vụ ủy quyền Visa ({totalGuestsCount} khách):</span>
                      <span>+{formatCurrency(visaServiceFeeTotal)}</span>
                    </div>
                  )}
                  <div className="flex justify-between pt-2 border-t border-[#E6E1DA] text-sm font-black text-[#0F172A]">

                    <span>Tổng đơn hàng:</span>

                    <span className="text-[#D95D39]">{formatCurrency(totalAfterDiscount)}</span>

                  </div>

                </div>



                {/* Amount to pay on website */}

                <div className="bg-emerald-500/10 border border-emerald-500/25 p-4 rounded-2xl text-xs space-y-1">

                  <div className="text-[#475569] font-medium">Tổng số tiền thanh toán hiển thị:</div>

                  <div className="text-2xl font-black text-emerald-700">{formatCurrency(finalPayAmount)}</div>

                  {paymentOption === 'DEPOSIT' && (

                    <div className="text-[10px] text-emerald-700 font-semibold">

                      (Đã áp dụng mức đặt cọc 30% giữ chỗ)

                    </div>

                  )}

                </div>



                <div className="flex flex-col gap-3">
                  <button
                    type="button"
                    disabled={isSubmitting}
                    onClick={handleSavePendingBooking}
                    className="w-full rounded-2xl bg-white border border-[#CBD5E1] hover:bg-[#F4F1EC] text-[#475569] py-3.5 text-xs font-bold transition flex items-center justify-center gap-2 disabled:opacity-50 disabled:cursor-not-allowed cursor-pointer"
                  >
                    {isSubmitting ? <Loader2 className="h-4 w-4 animate-spin" /> : <Package className="h-4 w-4" />}
                    {isSubmitting ? 'Đang xử lý đơn hàng...' : 'Lưu thông tin & Chờ thanh toán'}
                  </button>

                  <button
                    type="button"
                    disabled={isSubmitting}
                    onClick={handleInitiatePayment}
                    className="w-full rounded-2xl bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-400 hover:to-teal-400 text-white py-4 text-xs font-black transition shadow-[0_0_25px_rgba(16,185,129,0.35)] flex items-center justify-center gap-2 active:scale-95 cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed"
                  >
                    {isSubmitting ? <Loader2 className="h-4 w-4 animate-spin" /> : <QrCode className="h-4 w-4" />}
                    {isSubmitting
                      ? 'Đang khởi tạo thanh toán...'
                      : paymentMethod === 'VNPAY'
                        ? 'Thanh Toán Ngay (Thẻ Visa / MasterCard)'
                        : 'Thanh Toán Ngay (Quét mã QR)'}
                  </button>
                </div>



                <div className="flex items-center gap-2 text-[10px] text-[#526071] justify-center">

                  <ShieldCheck className="h-4 w-4 text-emerald-700" />{' '}
                  {paymentMethod === 'VNPAY'
                    ? 'Cổng thanh toán VNPay / Thẻ quốc tế (Chế độ Sandbox)'
                    : paymentMethod === 'MOMO'
                      ? 'Cổng thanh toán Ví điện tử MoMo (QR 24/7)'
                      : 'Cổng thanh toán VietQR chuẩn Napas 24/7'}

                </div>

              </div>

            </aside>



          </form>

        )}



        {/* PAYMENT QR MODAL */}

        <PaymentQrModal 

          isOpen={!!paymentBooking}

          onClose={() => setPaymentBooking(null)}

          booking={paymentBooking}

          onPaymentSuccess={handlePaymentSuccess}
          initialTab={paymentMethod === 'VNPAY' ? 'VISA' : paymentMethod === 'MOMO' ? 'MOMO' : 'VIETQR'}

        />



        {/* Voucher Selector Modal */}

        <VoucherSelectorModal

          isOpen={showVoucherModal}

          onClose={() => setShowVoucherModal(false)}

          orderTotal={subtotal}

          selectedCode={currentVoucherCode}

          onSelectVoucher={(code) => handleApplyVoucherOnCheckout(code)}

        />



      </div>

    </div>

  );

};

