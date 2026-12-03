import axiosClient from './axiosClient';
import { ApiResponse } from '../types/common';

export interface ContactFormData {
  name: string;
  email: string;
  phone?: string;
  subject?: string;
  message: string;
}

export interface ContactMessageItem {
  id: number;
  fullName: string;
  email: string;
  phone?: string;
  subject: string;
  message: string;
  status: 'NEW' | 'REPLIED' | string;
  adminReply?: string;
  repliedBy?: string;
  repliedAt?: string;
  createdAt?: string;
}

export const contactService = {
  sendContactMessage: async (data: ContactFormData) => {
    return await axiosClient.post('/contact', {
      fullName: data.name,
      email: data.email,
      phone: data.phone,
      subject: data.subject || 'Tư vấn du lịch',
      message: data.message,
    });
  },

  getAdminMessages: async (): Promise<ApiResponse<ContactMessageItem[]>> => {
    return await axiosClient.get('/contact/admin');
  },

  replyMessage: async (id: number, reply: string): Promise<ApiResponse<ContactMessageItem>> => {
    return await axiosClient.post(`/contact/admin/${id}/reply`, { reply });
  },
};
