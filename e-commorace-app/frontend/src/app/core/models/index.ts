export type ProductStatus = 'ACTIVE' | 'INACTIVE' | 'OUT_OF_STOCK';

export interface Product {
  id: number;
  sku: string;
  name: string;
  description?: string;
  category?: string;
  price: number;
  availableQuantity: number;
  reservedQuantity: number;
  totalQuantity: number;
  reorderThreshold?: number;
  status: ProductStatus;
}

export interface UserRegistration {
  username: string;
  email: string;
  password: string;
  firstName: string;
  lastName: string;
  roles?: string;
  phoneNumber?: string;
  address?: string;
  city?: string;
  state?: string;
  postalCode?: string;
  country?: string;
}

export interface User {
  id: number;
  username: string;
  email: string;
  firstName: string;
  lastName: string;
  phoneNumber?: string;
  address?: string;
  city?: string;
  state?: string;
  postalCode?: string;
  country?: string;
  active?: boolean;
  roles?: string;
}

export interface CartItem {
  id?: number;
  cartId?: number;
  productId: number;
  productName: string;
  price: number;
  quantity: number;
  totalPrice?: number;
}

export interface Cart {
  id?: number;
  userId: number;
  totalPrice: number;
  totalItems: number;
  items: CartItem[];
}

export type OrderStatus =
  | 'PENDING'
  | 'CONFIRMED'
  | 'PROCESSING'
  | 'SHIPPED'
  | 'DELIVERED'
  | 'CANCELLED';

export interface OrderItem {
  id?: number;
  orderId?: number;
  productId: number;
  productName: string;
  price: number;
  quantity: number;
  totalPrice?: number;
}

export interface Order {
  id: number;
  orderNumber: string;
  userId: number;
  totalAmount: number;
  status: OrderStatus;
  shippingAddress: string;
  shippingCity: string;
  shippingState: string;
  shippingPostalCode: string;
  shippingCountry: string;
  paymentId?: number;
  invoiceId?: number;
  items: OrderItem[];
}

export interface CreateOrder {
  userId: number;
  shippingAddress: string;
  shippingCity: string;
  shippingState: string;
  shippingPostalCode: string;
  shippingCountry: string;
  items: OrderItem[];
}

export type PaymentMethod = 'CREDIT_CARD' | 'DEBIT_CARD' | 'PAYPAL' | 'BANK_TRANSFER';
export type PaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REFUNDED';

export interface CreatePayment {
  orderId: number;
  userId: number;
  amount: number;
  paymentMethod: PaymentMethod;
  currency?: string;
  description?: string;
}

export interface Payment {
  id: number;
  transactionId: string;
  orderId: number;
  userId: number;
  amount: number;
  paymentMethod: PaymentMethod;
  status: PaymentStatus;
  currency?: string;
  description?: string;
}

export type InvoiceStatus = 'DRAFT' | 'ISSUED' | 'PAID' | 'CANCELLED';

export interface Invoice {
  id: number;
  invoiceNumber: string;
  orderId: number;
  userId: number;
  amount: number;
  taxAmount?: number;
  totalAmount: number;
  status: InvoiceStatus;
  billingAddress: string;
  billingCity: string;
  billingState: string;
  billingPostalCode: string;
  billingCountry: string;
  dueDate?: string;
  paymentDate?: string;
}

export type DeliveryStatus = 'PENDING' | 'SHIPPED' | 'IN_TRANSIT' | 'DELIVERED' | 'CANCELLED';

export interface Delivery {
  id: number;
  trackingNumber: string;
  orderId: number;
  userId: number;
  deliveryAddress: string;
  deliveryCity: string;
  deliveryState: string;
  deliveryPostalCode: string;
  deliveryCountry: string;
  status: DeliveryStatus;
  estimatedDeliveryDate?: string;
  actualDeliveryDate?: string;
  carrier?: string;
  trackingUrl?: string;
}

export interface OAuthTokenResponse {
  access_token: string;
  token_type: string;
  expires_in: number;
  refresh_token?: string;
  scope?: string;
}

export interface JwtClaims {
  sub: string;
  username?: string;
  roles?: string[];
  exp: number;
  scope?: string;
}

export interface ApiErrorResponse {
  timestamp?: string;
  status: number;
  error?: string;
  message?: string;
  validationErrors?: Record<string, string>;
}

export interface ShippingAddress {
  shippingAddress: string;
  shippingCity: string;
  shippingState: string;
  shippingPostalCode: string;
  shippingCountry: string;
}

export interface ProductFilterState {
  search: string;
  category: string | null;
  minPrice: number | null;
  maxPrice: number | null;
  inStockOnly: boolean;
  sortBy: 'name' | 'price-asc' | 'price-desc' | 'stock';
}

export interface CheckoutSession {
  shipping: ShippingAddress;
  paymentMethod: PaymentMethod;
  cardNumber?: string;
  cardHolder?: string;
  expiry?: string;
  cvv?: string;
}

export interface OrderTrackingView {
  order: Order;
  payment?: Payment;
  delivery?: Delivery;
  invoice?: Invoice;
}
