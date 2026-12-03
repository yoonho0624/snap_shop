import { createRouter, createWebHistory } from 'vue-router'
import { isLoggedIn } from '../api/auth'

const routes = [
  {
    path: '/',
    name: 'home',
    component: () => import('../views/HomeView.vue'),
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/LoginView.vue'),
  },
  {
    path: '/orders/:orderNo/checkout',
    name: 'checkout',
    component: () => import('../views/CheckoutView.vue'),
    meta: { requiresAuth: true },
  },
  // successUrl·failUrl. 토스가 결제창에서 이 주소로 돌려보낸다
  {
    path: '/payments/success',
    name: 'payment-success',
    component: () => import('../views/PaymentSuccessView.vue'),
    meta: { requiresAuth: true },
  },
  {
    path: '/payments/fail',
    name: 'payment-fail',
    component: () => import('../views/PaymentFailView.vue'),
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to) => {
  if (to.meta.requiresAuth && !isLoggedIn()) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
})

export default router
