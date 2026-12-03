import axiosClient from './axiosClient';
import { Booking, BookingCreateRequest } from '../types/booking';
import { ApiResponse } from '../types/common';

export const bookingService = {
  createBooking: async (data: BookingCreateRequest): Promise<ApiResponse<Booking>> => {
    return await axiosClient.post('/bookings', data);
  },

  getMyBookings: async (): Promise<ApiResponse<Booking[]>> => {
    return await axiosClient.get('/bookings/my-bookings');
  },

  getBookingById: async (id: number): Promise<ApiResponse<Booking>> => {
    return await axiosClient.get(`/bookings/${id}`);
  },

  cancelBooking: async (id: number): Promise<ApiResponse<Booking>> => {
    return await axiosClient.post(`/bookings/${id}/cancel`);
  },

  hideBooking: async (id: number): Promise<ApiResponse<Booking>> => {
    return await axiosClient.patch(`/bookings/${id}/hide`);
  },

  refundBooking: async (id: number, refundPercent?: number, reason?: string): Promise<ApiResponse<Booking>> => {
    return await axiosClient.post(`/bookings/${id}/refund`, null, {
      params: {
        ...(refundPercent !== undefined ? { refundPercent } : {}),
        ...(reason ? { reason } : {}),
      },
    });
  },

  checkInBooking: async (id: number, collectRemainingDeposit = false): Promise<ApiResponse<Booking>> => {
    return await axiosClient.post(`/bookings/${id}/check-in`, null, {
      params: { collectRemainingDeposit },
    });
  },

  updateBookingStatus: async (id: number, status: string, reason?: string): Promise<ApiResponse<Booking>> => {
    return await axiosClient.put(`/bookings/${id}/status`, null, {
      params: {
        status,
        ...(reason && reason.trim() ? { reason: reason.trim() } : {}),
      },
    });
  },

  getVendorBookings: async (): Promise<ApiResponse<Booking[]>> => {
    return await axiosClient.get('/vendor/bookings');
  },

  resetVendorRevenue: async (): Promise<ApiResponse<number>> => {
    return await axiosClient.delete('/vendor/revenue/reset');
  },

  validateVoucher: async (code: string, originalTotal: number): Promise<ApiResponse<{ voucherCode: string; discountAmount: number; finalTotal: number }>> => {
    return await axiosClient.post('/bookings/validate-voucher', { code, originalTotal });
  },

  resendETicket: async (bookingCode: string, email?: string): Promise<ApiResponse<string>> => {
    const url = email ? `/bookings/${bookingCode}/resend-eticket?email=${encodeURIComponent(email)}` : `/bookings/${bookingCode}/resend-eticket`;
    return await axiosClient.post(url);
  },
};
