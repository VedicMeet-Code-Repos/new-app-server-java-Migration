# Node.js to Spring Boot parity checklist

Node routes **785** | Java routes **762** | present **753** (no static finding: 251) | missing **9** | stays on Node (allow-listed) **23** | Java-only routes **9**

| Finding | Routes |
|---|---:|
| AUTH | 24 |
| DRIFT | 86 |
| STATUS | 132 |
| VALIDATION | 190 |
| VALIDATION(partial) | 150 |

## By area

| Area | Present | Missing | Stays on Node | Present with findings |
|---|---:|---:|---:|---:|
| `/admin` | 364 | 0 | 0 | 285 |
| `/analytics` | 6 | 0 | 0 | 2 |
| `/api` | 3 | 0 | 0 | 3 |
| `/auth` | 13 | 0 | 1 | 4 |
| `/check-all-payments` | 0 | 1 | 0 | 0 |
| `/clear-redis-unused-keys` | 0 | 0 | 1 | 0 |
| `/cons` | 37 | 0 | 0 | 11 |
| `/consultant-accepting-query` | 0 | 0 | 1 | 0 |
| `/consultant-availability-status-reset` | 0 | 1 | 0 | 0 |
| `/consultant-replied-query` | 0 | 0 | 1 | 0 |
| `/get-call-detail` | 0 | 1 | 0 | 0 |
| `/get-users` | 0 | 0 | 1 | 0 |
| `/health` | 1 | 0 | 0 | 1 |
| `/ip-address` | 0 | 0 | 1 | 0 |
| `/listening-for-silent-notification` | 0 | 0 | 1 | 0 |
| `/master` | 2 | 0 | 3 | 0 |
| `/notification-open-routes` | 1 | 6 | 0 | 1 |
| `/payment` | 3 | 0 | 0 | 3 |
| `/remove-chat-group` | 0 | 0 | 1 | 0 |
| `/send-chat-notification` | 0 | 0 | 1 | 0 |
| `/send-chat-notification-reply` | 0 | 0 | 1 | 0 |
| `/send-notification-test` | 0 | 0 | 1 | 0 |
| `/send-test-notification` | 0 | 0 | 1 | 0 |
| `/track` | 5 | 0 | 0 | 0 |
| `/updates` | 14 | 0 | 0 | 11 |
| `/user` | 60 | 0 | 3 | 26 |
| `/v1/banner` | 1 | 0 | 0 | 1 |
| `/v1/category` | 1 | 0 | 0 | 0 |
| `/v1/cms` | 1 | 0 | 0 | 1 |
| `/v1/cons` | 57 | 0 | 0 | 41 |
| `/v1/crypto` | 2 | 0 | 0 | 0 |
| `/v1/ecommerce` | 15 | 0 | 0 | 15 |
| `/v1/explore` | 5 | 0 | 0 | 1 |
| `/v1/feedback` | 1 | 0 | 0 | 0 |
| `/v1/gallery` | 2 | 0 | 0 | 2 |
| `/v1/growth` | 4 | 0 | 0 | 4 |
| `/v1/horoscope` | 2 | 0 | 0 | 2 |
| `/v1/intake` | 2 | 0 | 0 | 0 |
| `/v1/kundali` | 7 | 0 | 0 | 6 |
| `/v1/meditation` | 3 | 0 | 0 | 1 |
| `/v1/membership-discount` | 2 | 0 | 0 | 2 |
| `/v1/meta` | 1 | 0 | 0 | 1 |
| `/v1/migrations` | 0 | 0 | 1 | 0 |
| `/v1/music` | 7 | 0 | 0 | 3 |
| `/v1/notification` | 4 | 0 | 0 | 2 |
| `/v1/offers` | 10 | 0 | 0 | 7 |
| `/v1/payment` | 12 | 0 | 0 | 8 |
| `/v1/support` | 22 | 0 | 0 | 17 |
| `/v1/task` | 14 | 0 | 0 | 9 |
| `/v1/user` | 60 | 0 | 3 | 26 |
| `/v1/vastu-compass` | 4 | 0 | 0 | 2 |
| `/waitlist` | 3 | 0 | 0 | 3 |
| `/webhook` | 2 | 0 | 0 | 1 |
| `/website` | 0 | 0 | 1 | 0 |

## Missing in Java (9)

| Method | Node path | Node file | Node auth |
|---|---|---|---|
| GET | `/check-all-payments` | rest-apis\index.js | - |
| GET | `/consultant-availability-status-reset` | rest-apis\index.js | - |
| GET | `/get-call-detail` | rest-apis\index.js | - |
| GET | `/notification-open-routes/consultant-accepting-query` | rest-apis\modules\notification-open-routes.js | - |
| GET | `/notification-open-routes/consultant-replied-query` | rest-apis\modules\notification-open-routes.js | - |
| GET | `/notification-open-routes/remove-chat-group` | rest-apis\modules\notification-open-routes.js | - |
| GET | `/notification-open-routes/send-chat-notification` | rest-apis\modules\notification-open-routes.js | - |
| GET | `/notification-open-routes/send-chat-notification-reply` | rest-apis\modules\notification-open-routes.js | - |
| GET | `/notification-open-routes/send-test-notification` | rest-apis\modules\notification-open-routes.js | - |

## AUTH findings (24)

| Method | Path | Java handler | Detail |
|---|---|---|---|
| PUT | `/admin/auth/change_password` | AdminAuthController#changePassword | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/auth/details` | AdminAuthController#details | AUTH: Node is public, Java requires ['admin'] |
| GET | `/admin/auth/list` | AdminAuthController#list | AUTH: Node is public, Java requires ['admin'] |
| PUT | `/admin/auth/status_update` | AdminAuthController#status | AUTH: Node is public, Java requires ['admin'] |
| PUT | `/admin/auth/update` | AdminAuthController#update | AUTH: Node is public, Java requires ['admin'] |
| POST | `/admin/commonmessage/add-commonmessage` | AdminContentController#putCommonMessages | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/commonmessage/get-commonmessage` | AdminContentController#getCommonMessages | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/payout` | AdminPayoutController#list | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/payout/export` | AdminPayoutController#export | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/payout/export-with-period` | AdminPayoutController#exportWithPeriod | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/payout/specific-month` | AdminPayoutController#specificMonth | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| POST | `/admin/payout/upload-with-settlement` | AdminPayoutController#uploadWithSettlement | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/admin/waitlist` | AdminWaitlistController#grid | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| POST | `/admin/waitlist/end-waitlist` | AdminWaitlistController#end | AUTH: Node is public, Java requires ['admin', 'sub-admin'] |
| GET | `/analytics/summary` | AnalyticsController#summary | AUTH: Node ['consultant', 'user'] vs Java ['admin', 'consultant', 'sub-admin', 'user'] |
| DELETE | `/updates/clear` | UpdatesOperationsController#clear | AUTH: Node is public, Java requires ['admin'] |
| POST | `/updates/generate-manifest` | UpdatesOperationsController#generate | AUTH: Node is public, Java requires ['admin'] |
| POST | `/updates/theme/upload` | UpdatesOperationsController#uploadTheme | AUTH: Node is public, Java requires ['admin'] |
| POST | `/updates/upload-android-bundle` | UpdatesOperationsController#uploadAndroid | AUTH: Node is public, Java requires ['admin'] |
| POST | `/updates/upload-ios-bundle` | UpdatesOperationsController#uploadIos | AUTH: Node is public, Java requires ['admin'] |
| POST | `/v1/cons/consultationIntekeForm` | ConsultantLegacyController#consultationIntake | AUTH: Node ['consultant'] vs Java ['user'] |
| GET | `/v1/cons/order/history` | ConsultantMobileController#orderHistory | AUTH: Node ['consultant', 'user'] vs Java ['consultant'] |
| GET | `/v1/cons/user/waitlist` | ConsultantLegacyController#userWaitlist | AUTH: Node ['consultant'] vs Java ['user'] |
| GET | `/v1/cons/verify/wallet/balance` | ConsultantLegacyController#verifyWallet | AUTH: Node ['consultant'] vs Java ['user'] |

## VALIDATION findings (190)

| Method | Path | Java handler | Detail |
|---|---|---|---|
| PUT | `/admin/auth/change_password` | AdminAuthController#changePassword | VALIDATION: Node validateRequest(AdminValidator.ChangePasswordSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/auth/reset_password` | AdminAuthController#resetPassword | VALIDATION: Node validateRequest(AdminValidator.ResetPasswordSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/auth/sign_up` | AdminAuthController#signUp | VALIDATION: Node validateRequest(AdminValidator.SignUpSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/auth/status_update` | AdminAuthController#status | VALIDATION: Node validateRequest(AdminValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/banner/block_unblock` | AdminContentController#bannerStatus | VALIDATION: Node validateRequest(BannerValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/category/block_unblock` | AdminCategoryController#blockUnblock | VALIDATION: Node validateRequest(CategoryValidator.CategoryBlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/cms/add_content` | AdminCmsController#addContent | VALIDATION: Node validateRequest(CMSValidator.AddContentSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/cms/add_update` | AdminCmsController#addUpdate | VALIDATION: Node validateRequest(CMSValidator.AddUpdateCMSSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/cms/block_delete` | AdminCmsController#blockDelete | VALIDATION: Node validateRequest(CMSValidator.blockAndDeleteContentSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/cms/edit_content` | AdminCmsController#editContent | VALIDATION: Node validateRequest(CMSValidator.EditContentSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/community` | AdminCommunityController#list | VALIDATION: Node validateRequest(CommunityValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/community/add` | AdminCommunityController#add | VALIDATION: Node validateRequest(CommunityValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PATCH | `/admin/community/change/user/status` | AdminCommunityController#changeCommunityUserStatus | VALIDATION: Node validateRequest(CommunityValidator.communityUserStatus), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/community/member/chat/list` | AdminCommunityController#memberChatList | VALIDATION: Node validateRequest(CommunityValidator.memberListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/concern/add` | AdminConcernRemedyController#addAreaOfConcern | VALIDATION: Node validateRequest(ConcernRemedyValidator.AddConcernSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/concern/block_unblock` | AdminConcernRemedyController#blockUnblockAreaOfConcern | VALIDATION: Node validateRequest(ConcernRemedyValidator.BlockUnbockConcernSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/concern/remedy/add` | AdminConcernRemedyController#addAreaOfConcernRemedyMedia | VALIDATION: Node validateRequest(ConcernRemedyValidator.AddRemedySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/concern/remedy/block_unblock` | AdminConcernRemedyController#blockUnblockAreaOfConcernRemedyMedia | VALIDATION: Node validateRequest(ConcernRemedyValidator.BlockUnblockRemedySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/concern/remedy/update` | AdminConcernRemedyController#editAreaOfConcernRemedyMedia | VALIDATION: Node validateRequest(ConcernRemedyValidator.UpdateRemedySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/concern/update` | AdminConcernRemedyController#updateAreaOfConcern | VALIDATION: Node validateRequest(ConcernRemedyValidator.UpdateConcernSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant` | AdminConsultantController#list | VALIDATION: Node validateRequest(ConsultantValidator.listSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/approve` | ConsultantAuthController#approve | VALIDATION: Node validateRequest(ConsultantValidator.ConsApproveAndRejectIdSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/avg/rating` | AdminConsultantController#avgRating | VALIDATION: Node validateRequest(ConsultantValidator.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/block_unblock` | AdminConsultantController#blockUnblock | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/block_unblock_form16` | AdminConsultantController#blockUnblockForm16 | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockForms16Schema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/go_live` | AdminConsultantController#goLive | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/high_priority` | AdminConsultantController#highPriority | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/mark_green_tick` | AdminConsultantController#markGreenTick | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/online_offline` | AdminConsultantController#onlineOffline | VALIDATION: Node validateRequest(ConsultantValidator.listSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/refund/consultation` | AdminConsultantController#refundConsultation | VALIDATION: Node validateRequest(ConsultantValidator.refundConsultationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/consultant/remove_from_waitlist` | AdminConsultantController#removeFromWaitlist | VALIDATION: Node validateRequest(ConsultantValidator.removeWaitlistSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/send_warning` | AdminConsultantController#sendWarning | VALIDATION: Node validateRequest(ConsultantValidator.SendWarningSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/set_tags` | AdminConsultantController#setTags | VALIDATION: Node validateRequest(ConsultantValidator.setConsultantTagsSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/shopify/discount_coupon/add` | AdminConsultantController#addShopifyDiscountCoupon | VALIDATION: Node validateRequest(ConsultantValidator.ShopifyDiscountCouponAdd), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/consultant/shopify/discount_coupon/delete` | AdminConsultantController#deleteShopifyDiscountCoupon | VALIDATION: Node validateRequest(ConsultantValidator.ShopifyDiscountCouponDelete), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/shopify/discount_coupon/status` | AdminConsultantController#updateShopifyDiscountCouponStatus | VALIDATION: Node validateRequest(ConsultantValidator.ShopifyDiscountCouponUpdate), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/shopify/discount_coupon/update` | AdminConsultantController#updateShopifyDiscountCoupon | VALIDATION: Node validateRequest(ConsultantValidator.ShopifyDiscountCouponEdit), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/tags` | AdminConsultantController#createTag | VALIDATION: Node validateRequest(ConsultantValidator.tagSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/tags/update` | AdminConsultantController#updateTag | VALIDATION: Node validateRequest(ConsultantValidator.updateTagSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/consultant/tags/{}` | AdminConsultantController#deleteTag | VALIDATION: Node validateRequest(ConsultantValidator.deleteTagSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/toggle_fakeness` | AdminConsultantController#toggleFakeness | VALIDATION: Node validateRequest(ConsultantValidator.BlockUnblockForFakeReal), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/consultant/update_form16` | AdminConsultantController#updateForm16 | VALIDATION: Node validateRequest(ConsultantValidator.UpdateForms16Schema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/upload_form16` | AdminConsultantController#uploadForm16 | VALIDATION: Node validateRequest(ConsultantValidator.Forms16Schema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/wallet/addition` | AdminConsultantController#walletAddition | VALIDATION: Node validateRequest(ConsultantValidator.walletAmountSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/consultant/wallet/deduction` | AdminConsultantController#walletDeduction | VALIDATION: Node validateRequest(ConsultantValidator.walletAmountSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/dashboard/free_trail` | AdminDashboardController#freeTrail | VALIDATION: Node validateRequest(DashboardValidator.freeTrailSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/discount/add` | AdminMembershipDiscountController#add | VALIDATION: Node validateRequest(MembershipDiscountValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/discount/block_unblock` | AdminMembershipDiscountController#blockUnblock | VALIDATION: Node validateRequest(MembershipDiscountValidator.blockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/discount/offers/add` | AdminMembershipDiscountController#addOffers | VALIDATION: Node validateRequest(MembershipDiscountValidator.addOfferSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/discount/offers/update` | AdminMembershipDiscountController#editOffers | VALIDATION: Node validateRequest(MembershipDiscountValidator.editOfferSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/discount/update` | AdminMembershipDiscountController#update | VALIDATION: Node validateRequest(MembershipDiscountValidator.UpdateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/banner` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/banner` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/category` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/category` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/coupon` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/coupon` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/offer` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/offer` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/product` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/product` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/ecommerce/review` | EcommerceAdminController#create | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/ecommerce/review` | EcommerceAdminController#update | VALIDATION: Node validateRequest(EcommerceValidator.upsertSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/event/send_message` | AdminEventController#sendMessages | VALIDATION: Node validateRequest(EventValidator.sendSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/explore/add` | AdminExploreController#add | VALIDATION: Node validateRequest(ExploreValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/explore/add/Consultant_detail` | AdminExploreController#addConsultantDetail | VALIDATION: Node validateRequest(ExploreValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/explore/block_unblock` | AdminExploreController#blockUnblock | VALIDATION: Node validateRequest(ExploreValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/explore/update` | AdminExploreController#update | VALIDATION: Node validateRequest(ExploreValidator.UpdateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/explore/update_visiblity` | AdminExploreController#updateVisibility | VALIDATION: Node validateRequest(ExploreValidator.UpdateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/feedback/block_unblock` | AdminContentController#feedbackStatus | VALIDATION: Node validateRequest(FeedbackValidator.blockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/gallery/approve` | AdminGalleryController#approve | VALIDATION: Node validateRequest(GalleryValidator.ApproveSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/gift/block_unblock` | AdminContentController#giftStatus | VALIDATION: Node validateRequest(GiftValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/growth/category_add` | AdminGrowthTrainingController#addCategory | VALIDATION: Node validateRequest(GrowthTrainingValidator.AddCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/growth/category_block_unblock` | AdminGrowthTrainingController#blockUnblockCategory | VALIDATION: Node validateRequest(GrowthTrainingValidator.BlockUnblockCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/growth/category_update` | AdminGrowthTrainingController#updateCategory | VALIDATION: Node validateRequest(GrowthTrainingValidator.UpdateCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/growth/media_add` | AdminGrowthTrainingController#addMedia | VALIDATION: Node validateRequest(GrowthTrainingValidator.AddMediaSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/growth/media_block_unblock` | AdminGrowthTrainingController#blockUnblockMedia | VALIDATION: Node validateRequest(GrowthTrainingValidator.BlockUnblockMediaSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/growth/media_update` | AdminGrowthTrainingController#updateMedia | VALIDATION: Node validateRequest(GrowthTrainingValidator.UpdateMediaSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/meditation/category_block_unblock` | AdminMeditationController#blockUnblockCategory | VALIDATION: Node validateRequest(MeditationValidator.BlockUnbockCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/meditation/media_block_unblock` | AdminMeditationController#blockUnblockMedia | VALIDATION: Node validateRequest(MeditationValidator.BlockUnbockMediaSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/meditation/user_meditation_history` | AdminMeditationController#userMeditationHistory | VALIDATION: Node validateRequest(MeditationValidator.userMeditationHistorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/music/block_unblock` | AdminMusicController#blockUnblock | VALIDATION: Node validateRequest(MusicValidator.BlockUnbockCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/music/media_block_unblock` | AdminMusicController#mediaBlockUnblock | VALIDATION: Node validateRequest(MusicValidator.BlockUnbockMediaSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/notification` | AdminNotificationController#list | VALIDATION: Node validateRequest(NotificationValidator.ListNotificationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/notification/admin-notification` | AdminNotificationController#adminNotification | VALIDATION: Node validateRequest(NotificationValidator.ListNotificationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/notification/count` | AdminNotificationController#count | VALIDATION: Node validateRequest(NotificationValidator.NotificationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/notification/delete` | AdminNotificationController#delete | VALIDATION: Node validateRequest(NotificationValidator.DeleteSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/notification/read-notification` | AdminNotificationController#readNotification | VALIDATION: Node validateRequest(NotificationValidator.NotificationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/refer/approve` | AdminContentController#approveReferral | VALIDATION: Node validateRequest(ReferValidator.referIdSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/request/accept_reject` | AdminRequestController#acceptAndReject | VALIDATION: Node validateRequest(RequestValidator.acceptAndRejectSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/request/add` | AdminRequestController#add | VALIDATION: Node validateRequest(RequestValidator.addSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/request/update` | AdminRequestController#update | VALIDATION: Node validateRequest(RequestValidator.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/support/add` | AdminSupportController#add | VALIDATION: Node validateRequest(SupportValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/support/delete` | AdminSupportController#delete | VALIDATION: Node validateRequest(SupportValidator.DeleteSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/support/initiate_query` | AdminSupportController#initiate | VALIDATION: Node validateRequest(SupportMobileValidator.AdminInitiateQuerySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PATCH | `/admin/support/query_status` | AdminSupportController#queryStatus | VALIDATION: Node validateRequest(SupportValidator.QueryStatusUpdateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/support/support-insights` | AdminSupportController#insights | VALIDATION: Node validateRequest(SupportValidator.QueryListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/support/update` | AdminSupportController#update | VALIDATION: Node validateRequest(SupportValidator.UpdateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/user/block_unblock` | AdminUserController#status | VALIDATION: Node validateRequest(UserValidator.BlockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/user/cancel-waitlist` | AdminUserController#cancel | VALIDATION: Node validateRequest(UserValidator.CancelWaitlistSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/user/deletedDownload` | AdminUserController#deletedDownload | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/admin/user/download` | AdminUserController#userDownload | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list` | AdminUserController#list | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/booked-waitlist` | AdminUserController#booked | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/completed` | AdminUserController#completed | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/failed` | AdminUserController#failed | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/missed` | AdminUserController#missed | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/progress` | AdminUserController#progress | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list/waitlist` | AdminUserController#waiting | VALIDATION: Node validateRequest(UserValidator.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/user/list_marketing` | AdminUserController#marketing | VALIDATION: Node validateRequest(UserValidator.ListSchemamarketing), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/user/update_wallet` | AdminUserController#wallet | VALIDATION: Node validateRequest(UserValidator.UpdateWalletSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/vastu/add` | AdminVastuCompassController#add | VALIDATION: Node validateRequest(VastuValidator.AddCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/vastu/block_unblock` | AdminVastuCompassController#blockUnblock | VALIDATION: Node validateRequest(VastuValidator.blockUnblockSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/vastu/update` | AdminVastuCompassController#update | VALIDATION: Node validateRequest(VastuValidator.UpdateCategorySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/vastu/zone` | AdminVastuCompassController#zone | VALIDATION: Node validateRequest(VastuValidator.AddEditZoneSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/zodiac-message/bulk-update` | AdminZodiacMessageController#bulkUpdate | VALIDATION: Node validateRequest(ZodiacMessageValidator.bulkUpdateZodiacMessagesSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/admin/zodiac-message/create` | AdminZodiacMessageController#create | VALIDATION: Node validateRequest(ZodiacMessageValidator.createZodiacMessageSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/admin/zodiac-message/delete` | AdminZodiacMessageController#delete | VALIDATION: Node validateRequest(ZodiacMessageValidator.deleteZodiacMessageSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/admin/zodiac-message/update` | AdminZodiacMessageController#update | VALIDATION: Node validateRequest(ZodiacMessageValidator.updateZodiacMessageSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/auth/log_out` | MobileAuthController#logout | VALIDATION: Node validateRequest(userValidators.logOutSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/user/add-review` | UserWriteController#addReview | VALIDATION: Node validateRequest(UserValidators.ratingAndReviewSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/user/applied_coupon` | UserWriteController#appliedCoupon | VALIDATION: Node validateRequest(UserValidators.appliedCouponSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/user/consultant_details` | UserDiscoveryController#consultantDetails | VALIDATION: Node validateRequest(UserValidators.consultantDetailsSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/user/consultant_list` | UserDiscoveryController#consultantList | VALIDATION: Node validateRequest(UserValidators.consultantListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/user/decline_call` | UserWriteController#declineCall | VALIDATION: Node validateRequest(UserValidators.consultantRequestSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/user/live_like` | SocialController#liveLike | VALIDATION: Node validateRequest(UserValidators.liveLikeSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/user/review` | UserWriteController#review | VALIDATION: Node validateRequest(UserValidators.ratingListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/user/top_consultant_list` | UserDiscoveryController#topConsultantList | VALIDATION: Node validateRequest(UserValidators.consultantListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/user/update` | UserController#update | VALIDATION: Node validateRequest(UserValidators.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/user/user/update` | UserWriteController#userUpdate | VALIDATION: Node validateRequest(UserValidator.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cms/details` | CmsController#details | VALIDATION: Node validateRequest(cmsValidators.DetaisSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/availability/dashboard` | ConsultantMobileController#availabilityDashboard | VALIDATION: Node validateRequest(ConsultantValidators.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/broadcast_admin_message` | ConsultantMobileController#broadcastMessages | VALIDATION: Node validateRequest(ConsultantValidators.BroadcastMessageListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/check_mobile_email` | ConsultantSelfServiceController#checkMobileEmail | VALIDATION: Node validateRequest(ConsultantValidators.CheckEmailMobileSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/complete_event` | ConsultantSelfServiceController#completeEvents | VALIDATION: Node validateRequest(ConsultantValidators.listSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/consultationIntekeForm` | ConsultantLegacyController#consultationIntake | VALIDATION: Node validateRequest(ConsultantValidators.consultationIntekeFormValidation), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/dashboard/other/performance` | ConsultantLegacyController#otherPerformance | VALIDATION: Node validateRequest(ConsultantValidators.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/dashboard/performance/first` | ConsultantLegacyController#performanceFirst | VALIDATION: Node validateRequest(ConsultantValidators.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/dashboard/performance/second` | ConsultantLegacyController#performanceSecond | VALIDATION: Node validateRequest(ConsultantValidators.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/dashboard/performance/tag` | ConsultantLegacyController#performanceTag | VALIDATION: Node validateRequest(ConsultantValidators.avgRatingSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/education` | ConsultantSelfServiceController#educationJson | VALIDATION: Node validateRequest(ConsultantValidators.educationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/event_add` | ConsultantSelfServiceController#eventJson | VALIDATION: Node validateRequest(ConsultantValidators.eventSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/explore/add` | ConsultantExploreController#addJson | VALIDATION: Node validateRequest(ExploreValidator.AddSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/flag_pin` | ConsultantMobileController#flagPin | VALIDATION: Node validateRequest(ConsultantValidators.flagPinSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/request` | ConsultantSelfServiceController#requestJson | VALIDATION: Node validateRequest(ConsultantValidators.requestSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/review/reply` | ConsultantMobileController#reviewReply | VALIDATION: Node validateRequest(ConsultantValidators.reviewReplySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/set_availability` | ConsultantMobileController#setAvailability | VALIDATION: Node validateRequest(ConsultantValidators.availableSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/set_availability_status` | ConsultantMobileController#setAvailabilityStatus | VALIDATION: Node validateRequest(ConsultantValidators.availableStatus), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/signUp` | ConsultantAuthController#signUpJson | VALIDATION: Node validateRequest(ConsultantValidators.signUpSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/toggle` | ConsultantSelfServiceController#toggle | VALIDATION: Node validateRequest(ConsultantValidators.toggleSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/update` | ConsultantSelfServiceController#updateJson | VALIDATION: Node validateRequest(ConsultantValidators.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/wallet` | ConsultantMobileController#wallet | VALIDATION: Node validateRequest(ConsultantValidators.walletSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/cons/warning_acknowledge` | ConsultantSelfServiceController#acknowledgeWarning | VALIDATION: Node validateRequest(ConsultantValidators.warningIdSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/cons/warning_details` | ConsultantSelfServiceController#warningDetails | VALIDATION: Node validateRequest(ConsultantValidators.warningIdSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/cons/website_top_consultant_list` | ConsultantLegacyController#websiteTopConsultants | VALIDATION: Node validateRequest(UserValidators.consultantListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/growth/check` | GrowthTrainingController#check | VALIDATION: Node validateRequest(growthTrainingValidators.checkConsTrainingCompleteSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/growth/video_play` | GrowthTrainingController#play | VALIDATION: Node validateRequest(growthTrainingValidators.AddRecentSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/kundali/add` | KundaliController#add | VALIDATION: Node validateRequest(kundaliValidators.AddKundaliSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/kundali/update` | KundaliController#update | VALIDATION: Node validateRequest(kundaliValidators.UpdateKundaliSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/kundali/yogas` | KundaliController#yogas | VALIDATION: Node validateRequest(kundaliValidators.ListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/membership-discount/details` | MembershipDiscountController#details | VALIDATION: Node validateRequest(membershipDiscountValidators.detailsSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/notification/mark_read` | NotificationController#markRead | VALIDATION: Node validateRequest(notificationValidators.NotificationSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/payment/confirm` | MobilePaymentController#confirm | VALIDATION: Node validateRequest(TransactionValidators.orderConfirmSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/payment/create` | MobilePaymentController#create | VALIDATION: Node validateRequest(TransactionValidators.orderCreateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/payment/init` | MobilePaymentController#initiate | VALIDATION: Node validateRequest(TransactionValidators.orderInitiateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/payment/membership_purchase` | MobilePaymentController#membership | VALIDATION: Node validateRequest(TransactionValidators.membershipSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/payment/via_wallet` | MobilePaymentController#viaWallet | VALIDATION: Node validateRequest(TransactionValidators.walletDeductSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/support/admin_query` | SupportController#adminQuery | VALIDATION: Node validateRequest(supportValidators.QueryListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/support/bot/raise-ticket` | SupportBotController#ticketJson | VALIDATION: Node validateRequest(supportValidators.RaiseBotTicketSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/support/chat_send` | SupportController#chatSend | VALIDATION: Node validateRequest(supportValidators.ChatInitSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/support/consultant/support_queries` | SupportController#consultantSupportQueries | VALIDATION: Node validateRequest(supportValidators.UserCustomerQuerySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/support/costomer_query` | SupportController#customerQuery | VALIDATION: Node validateRequest(supportValidators.UserCustomerQuerySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/support/costomer_query_init` | SupportController#customerQueryInit | VALIDATION: Node validateRequest(supportValidators.CustomerQuerySendSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/support/initiate_query` | SupportController#initiateQuery | VALIDATION: Node validateRequest(supportValidators.InitiateQuerySchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/support/queries/{}/check` | SupportBotController#check | VALIDATION: Node validateRequest(supportValidators.QueryCheckSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/support/query` | SupportController#query | VALIDATION: Node validateRequest(supportValidators.QueryListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/task/cons_add` | TaskRemedyController#consultantAdd | VALIDATION: Node validateRequest(TaskRemedyValidator.consAddTaskSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| DELETE | `/v1/task/cons_delete` | TaskRemedyController#consultantDelete | VALIDATION: Node validateRequest(TaskRemedyValidator.consTaskIdSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/task/cons_update` | TaskRemedyController#consultantUpdate | VALIDATION: Node validateRequest(TaskRemedyValidator.consEditTaskSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/user/add-review` | UserWriteController#addReview | VALIDATION: Node validateRequest(UserValidators.ratingAndReviewSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/user/applied_coupon` | UserWriteController#appliedCoupon | VALIDATION: Node validateRequest(UserValidators.appliedCouponSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/user/consultant_details` | UserDiscoveryController#consultantDetails | VALIDATION: Node validateRequest(UserValidators.consultantDetailsSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/user/consultant_list` | UserDiscoveryController#consultantList | VALIDATION: Node validateRequest(UserValidators.consultantListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/user/decline_call` | UserWriteController#declineCall | VALIDATION: Node validateRequest(UserValidators.consultantRequestSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/user/live_like` | SocialController#liveLike | VALIDATION: Node validateRequest(UserValidators.liveLikeSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/user/review` | UserWriteController#review | VALIDATION: Node validateRequest(UserValidators.ratingListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| POST | `/v1/user/top_consultant_list` | UserDiscoveryController#topConsultantList | VALIDATION: Node validateRequest(UserValidators.consultantListSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/user/update` | UserController#update | VALIDATION: Node validateRequest(UserValidators.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| PUT | `/v1/user/user/update` | UserWriteController#userUpdate | VALIDATION: Node validateRequest(UserValidator.updateSchema), Java validates nothing (no JoiValidation, no typed/required params) |
| GET | `/v1/vastu-compass` | VastuCompassController#list | VALIDATION: Node validateRequest(vastuValidators.listSchema), Java validates nothing (no JoiValidation, no typed/required params) |

## VALIDATION(partial) findings (150)

| Method | Path | Java handler | Detail |
|---|---|---|---|
| GET | `/admin/auth/details` | AdminAuthController#details | VALIDATION(partial): Node validateRequest(AdminValidator.DetailsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/auth/forgot_password` | AdminAuthController#forgotPassword | VALIDATION(partial): Node validateRequest(AdminValidator.ForgotPasswordSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/auth/list` | AdminAuthController#list | VALIDATION(partial): Node validateRequest(AdminValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/banner/add` | AdminContentController#addBanner | VALIDATION(partial): Node validateRequest(BannerValidator.AddSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/banner/edit` | AdminContentController#editBanner | VALIDATION(partial): Node validateRequest(BannerValidator.EditSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/banner/list` | AdminContentController#listBanners | VALIDATION(partial): Node validateRequest(BannerValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/category` | AdminCategoryController#list | VALIDATION(partial): Node validateRequest(CategoryValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/category/add` | AdminCategoryController#add | VALIDATION(partial): Node validateRequest(CategoryValidator.AddSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/category/add_media` | AdminCategoryController#addMedia | VALIDATION(partial): Node validateRequest(CategoryValidator.AddMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/category/media_list` | AdminCategoryController#mediaList | VALIDATION(partial): Node validateRequest(CategoryValidator.MedialistSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/category/update` | AdminCategoryController#update | VALIDATION(partial): Node validateRequest(CategoryValidator.UpdateSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/category/update_media` | AdminCategoryController#updateMedia | VALIDATION(partial): Node validateRequest(CategoryValidator.UpdateMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/cms` | AdminCmsController#details | VALIDATION(partial): Node validateRequest(CMSValidator.GetCmsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/cms/list_content` | AdminCmsController#listContent | VALIDATION(partial): Node validateRequest(CMSValidator.ListContentSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/community/member/list` | AdminCommunityController#memberList | VALIDATION(partial): Node validateRequest(CommunityValidator.memberListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/concern` | AdminConcernRemedyController#listAreaOfConcern | VALIDATION(partial): Node validateRequest(ConcernRemedyValidator.ListConcernSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/concern/remedy` | AdminConcernRemedyController#listAreaOfConcernRemedyMedia | VALIDATION(partial): Node validateRequest(ConcernRemedyValidator.ListConcernRemedySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant-insights/insights` | AdminConsultantInsightsController#insights | VALIDATION(partial): Node validateRequest(ConsultantInsightsValidator.getConsultantInsightsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant-insights/insights/summary` | AdminConsultantInsightsController#summary | VALIDATION(partial): Node validateRequest(ConsultantInsightsValidator.getConsultantInsightsSummarySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/availibility/rate` | AdminConsultantController#availibilityRate | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/avg/talk/time` | AdminConsultantController#avgTalkTime | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/chat/total` | AdminConsultantController#totalChat | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/customer/retention` | AdminConsultantController#customerRetention | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/customer/satisfaction` | AdminConsultantController#customerSatisfaction | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/delete/list` | AdminConsultantController#deleteList | VALIDATION(partial): Node validateRequest(ConsultantValidator.deleteListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/details` | AdminConsultantController#details | VALIDATION(partial): Node validateRequest(ConsultantValidator.ConsIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/download` | AdminConsultantController#download | VALIDATION(partial): Node validateRequest(ConsultantValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/form16` | AdminConsultantController#form16 | VALIDATION(partial): Node validateRequest(ConsultantValidator.ListForms16Schema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/log_out` | AdminConsultantController#logOut | VALIDATION(partial): Node validateRequest(ConsultantValidator.DetailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/loyal/customer` | AdminConsultantController#loyalCustomer | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/new/customer/conversion` | AdminConsultantController#newCustomerConversion | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/new/customer/rating` | AdminConsultantController#newCustomerRating | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/new/user/conversion` | AdminConsultantController#newUserConversion | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/new/user/serve/properly` | AdminConsultantController#newUserServeProperly | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/numerical-analytics` | AdminConsultantController#numericalAnalytics | VALIDATION(partial): Node validateRequest(ConsultantValidator.ConsIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/order_history` | AdminConsultantController#orderHistory | VALIDATION(partial): Node validateRequest(ConsultantValidator.OrderHistorySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/shopify/discount_coupon` | AdminConsultantController#shopifyDiscountCoupon | VALIDATION(partial): Node validateRequest(ConsultantValidator.ShopifyDiscountCouponList); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/shopify/order` | AdminConsultantController#shopifyOrder | VALIDATION(partial): Node validateRequest(ConsultantValidator.ShopifyOrderList); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/shopify/order/commission` | AdminConsultantController#shopifyOrderCommission | VALIDATION(partial): Node validateRequest(ConsultantValidator.ShopifyOrderCommission); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/user/retention` | AdminConsultantController#userRetention | VALIDATION(partial): Node validateRequest(ConsultantValidator.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/consultant/waitlist` | AdminConsultantController#waitlist | VALIDATION(partial): Node validateRequest(ConsultantValidator.OrderHistorySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/dashboard/graph` | AdminDashboardController#graph | VALIDATION(partial): Node validateRequest(DashboardValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/discount` | AdminMembershipDiscountController#list | VALIDATION(partial): Node validateRequest(MembershipDiscountValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/discount/details` | AdminMembershipDiscountController#details | VALIDATION(partial): Node validateRequest(MembershipDiscountValidator.detailsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/discount/offers` | AdminMembershipDiscountController#listOffers | VALIDATION(partial): Node validateRequest(MembershipDiscountValidator.listOfferSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/discount/offers/block_unblock` | AdminMembershipDiscountController#blockUnblockOffers | VALIDATION(partial): Node validateRequest(MembershipDiscountValidator.blockUnblockOfferSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/ecommerce/list` | EcommerceAdminController#listRequest | VALIDATION(partial): Node validateRequest(EcommerceValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/ecommerce/status` | EcommerceAdminController#statusJson | VALIDATION(partial): Node validateRequest(EcommerceValidator.statusSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| DELETE | `/admin/ecommerce/{}/{}` | EcommerceAdminController#remove | VALIDATION(partial): Node validateRequest(EcommerceValidator.idSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/event` | AdminEventController#list | VALIDATION(partial): Node validateRequest(EventValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/explore` | AdminExploreController#list | VALIDATION(partial): Node validateRequest(ExploreValidator.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/explore/details` | AdminExploreController#details | VALIDATION(partial): Node validateRequest(ExploreValidator.ExploreIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/explore/likes_comments` | AdminExploreController#likesComments | VALIDATION(partial): Node validateRequest(ExploreValidator.ExploreIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/feedback` | AdminContentController#listFeedback | VALIDATION(partial): Node validateRequest(FeedbackValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/gallery` | AdminGalleryController#list | VALIDATION(partial): Node validateRequest(GalleryValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/gallery/add` | AdminGalleryController#add | VALIDATION(partial): Node validateRequest(GalleryValidator.addSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| DELETE | `/admin/gallery/delete` | AdminGalleryController#delete | VALIDATION(partial): Node validateRequest(GalleryValidator.deleteSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/gallery/details` | AdminGalleryController#details | VALIDATION(partial): Node validateRequest(GalleryValidator.GalleryListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/gift` | AdminContentController#listGifts | VALIDATION(partial): Node validateRequest(GiftValidator.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/gift/add` | AdminContentController#addGift | VALIDATION(partial): Node validateRequest(GiftValidator.AddSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/gift/update` | AdminContentController#editGift | VALIDATION(partial): Node validateRequest(GiftValidator.UpdateSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/growth/category_details` | AdminGrowthTrainingController#categoryDetails | VALIDATION(partial): Node validateRequest(GrowthTrainingValidator.detailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/growth/category_list` | AdminGrowthTrainingController#categoryList | VALIDATION(partial): Node validateRequest(GrowthTrainingValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/growth/media_details` | AdminGrowthTrainingController#mediaDetails | VALIDATION(partial): Node validateRequest(GrowthTrainingValidator.detailMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/growth/media_list` | AdminGrowthTrainingController#mediaList | VALIDATION(partial): Node validateRequest(GrowthTrainingValidator.listMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/meditation/category_add` | AdminMeditationController#addCategory | VALIDATION(partial): Node validateRequest(MeditationValidator.AddCategorySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/meditation/category_details` | AdminMeditationController#categoryDetails | VALIDATION(partial): Node validateRequest(MeditationValidator.detailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/meditation/category_list` | AdminMeditationController#categoryList | VALIDATION(partial): Node validateRequest(MeditationValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/meditation/category_update` | AdminMeditationController#updateCategory | VALIDATION(partial): Node validateRequest(MeditationValidator.UpdateCategorySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/meditation/media_add` | AdminMeditationController#addMedia | VALIDATION(partial): Node validateRequest(MeditationValidator.AddMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/meditation/media_details` | AdminMeditationController#mediaDetails | VALIDATION(partial): Node validateRequest(MeditationValidator.detailMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/meditation/media_list` | AdminMeditationController#mediaList | VALIDATION(partial): Node validateRequest(MeditationValidator.listMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/meditation/media_update` | AdminMeditationController#updateMedia | VALIDATION(partial): Node validateRequest(MeditationValidator.UpdateMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/meditation/meditation_insights` | AdminMeditationController#meditationInsights | VALIDATION(partial): Node validateRequest(MeditationValidator.meditationInsightsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/music/add` | AdminMusicController#add | VALIDATION(partial): Node validateRequest(MusicValidator.AddCategorySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/music/add_media` | AdminMusicController#addMedia | VALIDATION(partial): Node validateRequest(MusicValidator.AddMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/music/details` | AdminMusicController#details | VALIDATION(partial): Node validateRequest(MusicValidator.detailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/music/details_media` | AdminMusicController#detailsMedia | VALIDATION(partial): Node validateRequest(MusicValidator.detailMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| PUT | `/admin/music/edit_media` | AdminMusicController#editMedia | VALIDATION(partial): Node validateRequest(MusicValidator.EditMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/music/list` | AdminMusicController#list | VALIDATION(partial): Node validateRequest(MusicValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/music/media_list` | AdminMusicController#mediaList | VALIDATION(partial): Node validateRequest(MusicValidator.listMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/notification/schedule` | AdminNotificationController#schedule | VALIDATION(partial): Node validateRequest(NotificationValidator.AddScheduledNotificationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/notification/scheduled` | AdminNotificationController#scheduled | VALIDATION(partial): Node validateRequest(NotificationValidator.ScheduledNotificationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| DELETE | `/admin/notification/scheduled/cancel` | AdminNotificationController#cancelScheduled | VALIDATION(partial): Node validateRequest(NotificationValidator.CancelScheduledNotificationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/notification/send` | AdminNotificationController#send | VALIDATION(partial): Node validateRequest(NotificationValidator.SendNotificationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/refer` | AdminContentController#listReferrals | VALIDATION(partial): Node validateRequest(ReferValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/request` | AdminRequestController#list | VALIDATION(partial): Node validateRequest(RequestValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/request/details` | AdminRequestController#details | VALIDATION(partial): Node validateRequest(RequestValidator.detailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/support` | AdminSupportController#list | VALIDATION(partial): Node validateRequest(SupportValidator.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/support/chat` | AdminSupportController#chats | VALIDATION(partial): Node validateRequest(SupportValidator.QueryChatListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/support/chat_send` | AdminSupportController#chatMultipart | VALIDATION(partial): Node validateRequest(SupportValidator.ChatInitSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/support/get_chat_history` | AdminSupportController#history | VALIDATION(partial): Node validateRequest(SupportMobileValidator.QueryListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/support/query` | AdminSupportController#queries | VALIDATION(partial): Node validateRequest(SupportValidator.QueryListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/admin/support/refund/amount` | AdminSupportController#refund | VALIDATION(partial): Node validateRequest(SupportValidator.refundAmountValidation); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/transaction` | AdminTransactionController#list | VALIDATION(partial): Node validateRequest(TransactionValidator.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user-insights/insights` | AdminUserInsightsController#insights | VALIDATION(partial): Node validateRequest(UserInsightsValidator.getUserInsightsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user-insights/insights/summary` | AdminUserInsightsController#summary | VALIDATION(partial): Node validateRequest(UserInsightsValidator.getUserInsightsSummarySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user-insights/users/one-consultation` | AdminUserInsightsController#oneConsultation | VALIDATION(partial): Node validateRequest(UserInsightsValidator.getUsersWithOneConsultationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user/delete/list` | AdminUserController#deleted | VALIDATION(partial): Node validateRequest(UserValidator.deleteListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user/details` | AdminUserController#details | VALIDATION(partial): Node validateRequest(UserValidator.DetailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user/history` | AdminUserController#history | VALIDATION(partial): Node validateRequest(UserValidator.OrderRemedyHistoryListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user/log_out` | AdminUserController#logout | VALIDATION(partial): Node validateRequest(UserValidator.DetailSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/user/numerical-analytics` | AdminUserController#analytics | VALIDATION(partial): Node validateRequest(UserValidator.NumericalAnalyticSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/vastu` | AdminVastuCompassController#list | VALIDATION(partial): Node validateRequest(VastuValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/vastu/zone/details` | AdminVastuCompassController#zoneDetails | VALIDATION(partial): Node validateRequest(VastuValidator.DetailsZoneSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/zodiac-message/get` | AdminZodiacMessageController#get | VALIDATION(partial): Node validateRequest(ZodiacMessageValidator.getZodiacMessageSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/zodiac-message/list` | AdminZodiacMessageController#list | VALIDATION(partial): Node validateRequest(ZodiacMessageValidator.listZodiacMessagesSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/zodiac-message/personalized` | AdminZodiacMessageController#personalized | VALIDATION(partial): Node validateRequest(ZodiacMessageValidator.getPersonalizedMessageSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/admin/zodiac-message/user-personalized` | AdminZodiacMessageController#userPersonalized | VALIDATION(partial): Node validateRequest(ZodiacMessageValidator.getUserPersonalizedMessageSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/auth/details` | MobileAuthController#details | VALIDATION(partial): Node validateRequest(userValidators.GetDetailsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/auth/version` | MobileAuthController#version | VALIDATION(partial): Node validateRequest(userValidators.versionSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/banner` | BannerController#home | VALIDATION(partial): Node validateRequest(BannerValidator.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/availability` | ConsultantMobileController#availability | VALIDATION(partial): Node validateRequest(ConsultantValidators.avgRatingSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/bank_request_history` | ConsultantHistoryController#bank | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/boost` | ConsultantLegacyController#boost | VALIDATION(partial): Node validateRequest(ConsultantValidators.boostSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/event_list` | ConsultantSelfServiceController#eventList | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/form16` | ConsultantMobileController#form16 | VALIDATION(partial): Node validateRequest(ConsultantValidators.ListForms16Schema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/notice_board` | ConsultantSelfServiceController#notices | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/notice_board/details` | ConsultantSelfServiceController#noticeDetails | VALIDATION(partial): Node validateRequest(ConsultantValidators.noticeBoardDetailsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/pan_bank_details` | ConsultantSelfServiceController#bankOrPan | VALIDATION(partial): Node validateRequest(ConsultantValidators.bankAndPanSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/pan_request_history` | ConsultantHistoryController#pan | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/pay_slip` | ConsultantLegacyController#paySlip | VALIDATION(partial): Node validateRequest(ConsultantValidators.payslipSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/price_request_list` | ConsultantMobileController#priceRequests | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/review` | ConsultantMobileController#reviews | VALIDATION(partial): Node validateRequest(ConsultantValidators.ratingListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/verify/wallet/balance` | ConsultantLegacyController#verifyWallet | VALIDATION(partial): Node validateRequest(ConsultantValidators.verifyWalletBalance); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/cons/warning_list` | ConsultantSelfServiceController#warnings | VALIDATION(partial): Node validateRequest(ConsultantValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/explore` | ExploreController#list | VALIDATION(partial): Node validateRequest(ExploreValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/gallery` | GalleryController#list | VALIDATION(partial): Node validateRequest(galleryValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/v1/gallery/add` | GalleryController#add | VALIDATION(partial): Node validateRequest(galleryValidators.addSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/growth/category` | GrowthTrainingController#categories | VALIDATION(partial): Node validateRequest(growthTrainingValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/growth/media` | GrowthTrainingController#media | VALIDATION(partial): Node validateRequest(growthTrainingValidators.listMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/horoscope` | HoroscopeController#list | VALIDATION(partial): Node validateRequest(horoscopeValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/horoscope/details` | HoroscopeController#details | VALIDATION(partial): Node validateRequest(horoscopeValidators.detailsSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/kundali` | KundaliController#list | VALIDATION(partial): Node validateRequest(kundaliValidators.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/kundali/details` | KundaliController#details | VALIDATION(partial): Node validateRequest(kundaliValidators.KundaliIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/kundali/match_making` | KundaliController#matches | VALIDATION(partial): Node validateRequest(kundaliValidators.ListSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/meditation` | MeditationController#list | VALIDATION(partial): Node validateRequest(meditationValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/membership-discount` | MembershipDiscountController#list | VALIDATION(partial): Node validateRequest(membershipDiscountValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/music` | MusicController#list | VALIDATION(partial): Node validateRequest(musicValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/music/fav_list` | MusicController#favorites | VALIDATION(partial): Node validateRequest(musicValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/music/media` | MusicController#media | VALIDATION(partial): Node validateRequest(musicValidators.listMediaSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/notification` | NotificationController#list | VALIDATION(partial): Node validateRequest(notificationValidators.ListNotificationSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/v1/support/refund/amount` | SupportController#refundAmount | VALIDATION(partial): Node validateRequest(supportValidators.refundAmountValidation); Java only has typed/required request-param binding, no JoiValidation guard |
| POST | `/v1/task/add_order_task_remedy` | TaskRemedyController#addOrderRemedy | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.orderRemedyNotesAddSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/task/area_of_concern` | TaskRemedyController#area | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.areaOfRemedySchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/task/cons_details` | TaskRemedyController#consultantDetails | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.consTaskIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/task/cons_list` | TaskRemedyController#consultantList | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.conslistSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/task/details` | TaskRemedyController#details | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.taskRemedyIdSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/task/list` | TaskRemedyController#list | VALIDATION(partial): Node validateRequest(TaskRemedyValidator.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |
| GET | `/v1/vastu-compass/report_list` | VastuCompassController#reportList | VALIDATION(partial): Node validateRequest(vastuValidators.listSchema); Java only has typed/required request-param binding, no JoiValidation guard |

## STATUS findings (132)

| Method | Path | Java handler | Detail |
|---|---|---|---|
| POST | `/admin/auth/sign_up` | AdminAuthController#signUp | STATUS: Node sets [500], Java sets [401, 500] |
| POST | `/admin/commonmessage/add-commonmessage` | AdminContentController#putCommonMessages | STATUS: Node sets [500], Java sets - |
| GET | `/admin/commonmessage/get-commonmessage` | AdminContentController#getCommonMessages | STATUS: Node sets [500], Java sets - |
| GET | `/admin/count-tracking/dashboard` | AdminCountTrackingController#dashboard | STATUS: Node sets [500], Java sets - |
| GET | `/admin/count-tracking/entries/{}` | AdminCountTrackingController#entries | STATUS: Node sets [500], Java sets - |
| DELETE | `/admin/count-tracking/entry/{}` | AdminCountTrackingController#deleteEntry | STATUS: Node sets [404, 500], Java sets - |
| GET | `/admin/count-tracking/entry/{}` | AdminCountTrackingController#entry | STATUS: Node sets [404, 500], Java sets - |
| PUT | `/admin/count-tracking/entry/{}/assign` | AdminCountTrackingController#assign | STATUS: Node sets [500], Java sets - |
| PUT | `/admin/count-tracking/entry/{}/priority` | AdminCountTrackingController#updatePriority | STATUS: Node sets [500], Java sets - |
| PUT | `/admin/count-tracking/entry/{}/status` | AdminCountTrackingController#updateStatus | STATUS: Node sets [500], Java sets - |
| POST | `/admin/count-tracking/mark-read` | AdminCountTrackingController#markRead | STATUS: Node sets [500], Java sets - |
| GET | `/admin/count-tracking/stats/overview` | AdminCountTrackingController#stats | STATUS: Node sets [500], Java sets - |
| POST | `/admin/count-tracking/track-entry` | AdminCountTrackingController#trackEntry | STATUS: Node sets [201, 500], Java sets - |
| POST | `/admin/count-tracking/track-support/{}` | AdminCountTrackingController#trackSupport | STATUS: Node sets [400, 404, 500], Java sets - |
| GET | `/admin/count-tracking/unread-counts` | AdminCountTrackingController#unreadCounts | STATUS: Node sets [400, 500], Java sets - |
| POST | `/admin/ecommerce/banner` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/banner` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| POST | `/admin/ecommerce/category` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/category` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| POST | `/admin/ecommerce/coupon` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/coupon` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| GET | `/admin/ecommerce/list` | EcommerceAdminController#listRequest | STATUS: Node sets -, Java sets [500] |
| POST | `/admin/ecommerce/offer` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/offer` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| POST | `/admin/ecommerce/product` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/product` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| POST | `/admin/ecommerce/review` | EcommerceAdminController#create | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/review` | EcommerceAdminController#update | STATUS: Node sets -, Java sets [500] |
| PUT | `/admin/ecommerce/status` | EcommerceAdminController#statusJson | STATUS: Node sets -, Java sets [500] |
| DELETE | `/admin/ecommerce/{}/{}` | EcommerceAdminController#remove | STATUS: Node sets -, Java sets [500] |
| GET | `/admin/notifications-messages` | AdminNotificationMessageController#list | STATUS: Node sets [500], Java sets - |
| POST | `/admin/notifications-messages` | AdminNotificationMessageController#create | STATUS: Node sets [201, 400, 500], Java sets - |
| POST | `/admin/notifications-messages/bulk` | AdminNotificationMessageController#bulk | STATUS: Node sets [400, 500], Java sets - |
| GET | `/admin/notifications-messages/categories` | AdminNotificationMessageController#categories | STATUS: Node sets [500], Java sets - |
| GET | `/admin/notifications-messages/export` | AdminNotificationMessageController#export | STATUS: Node sets [500], Java sets - |
| POST | `/admin/notifications-messages/import` | AdminNotificationMessageController#importMessages | STATUS: Node sets [400, 500], Java sets - |
| GET | `/admin/notifications-messages/languages` | AdminNotificationMessageController#languages | STATUS: Node sets [500], Java sets - |
| POST | `/admin/notifications-messages/reset-usage` | AdminNotificationMessageController#resetUsage | STATUS: Node sets [500], Java sets - |
| GET | `/admin/notifications-messages/stats/overview` | AdminNotificationMessageController#stats | STATUS: Node sets [500], Java sets - |
| GET | `/admin/notifications-messages/target-audiences` | AdminNotificationMessageController#targetAudiences | STATUS: Node sets [500], Java sets - |
| DELETE | `/admin/notifications-messages/{}` | AdminNotificationMessageController#delete | STATUS: Node sets [400, 404, 500], Java sets - |
| GET | `/admin/notifications-messages/{}` | AdminNotificationMessageController#get | STATUS: Node sets [400, 404, 500], Java sets - |
| PUT | `/admin/notifications-messages/{}` | AdminNotificationMessageController#update | STATUS: Node sets [400, 404, 500], Java sets - |
| POST | `/admin/notifications-messages/{}/test` | AdminNotificationMessageController#test | STATUS: Node sets [400, 404, 500], Java sets - |
| GET | `/admin/v1/coupons-v2` | AdminCouponsV2Controller#list | STATUS: Node sets [500], Java sets - |
| POST | `/admin/v1/coupons-v2` | AdminCouponsV2Controller#create | STATUS: Node sets [201, 400, 409], Java sets - |
| POST | `/admin/v1/coupons-v2/validate` | AdminCouponsV2Controller#validate | STATUS: Node sets [400], Java sets - |
| DELETE | `/admin/v1/coupons-v2/{}` | AdminCouponsV2Controller#deactivate | STATUS: Node sets [500], Java sets - |
| GET | `/admin/v1/coupons-v2/{}` | AdminCouponsV2Controller#single | STATUS: Node sets [404, 500], Java sets - |
| PUT | `/admin/v1/coupons-v2/{}` | AdminCouponsV2Controller#update | STATUS: Node sets [404, 500], Java sets - |
| GET | `/admin/v1/influencers` | AdminInfluencersController#list | STATUS: Node sets [500], Java sets - |
| POST | `/admin/v1/influencers` | AdminInfluencersController#create | STATUS: Node sets [201, 400, 409, 500], Java sets - |
| DELETE | `/admin/v1/influencers/{}` | AdminInfluencersController#deactivate | STATUS: Node sets [500], Java sets - |
| GET | `/admin/v1/influencers/{}` | AdminInfluencersController#single | STATUS: Node sets [404, 500], Java sets - |
| PUT | `/admin/v1/influencers/{}` | AdminInfluencersController#update | STATUS: Node sets [404, 500], Java sets - |
| GET | `/admin/v1/influencers/{}/ledger` | AdminInfluencersController#ledger | STATUS: Node sets [500], Java sets - |
| GET | `/admin/v1/influencers/{}/metrics` | AdminInfluencersController#metrics | STATUS: Node sets [500], Java sets - |
| POST | `/admin/v1/influencers/{}/settle` | AdminInfluencersController#settle | STATUS: Node sets [201, 400], Java sets - |
| GET | `/admin/v1/influencers/{}/settlement-preview` | AdminInfluencersController#settlementPreview | STATUS: Node sets [400, 500], Java sets - |
| GET | `/admin/v1/influencers/{}/settlements` | AdminInfluencersController#settlements | STATUS: Node sets [500], Java sets - |
| POST | `/api/wallet/check-paytm-status` | InternalPaymentController#paytm | STATUS: Node sets [400, 500], Java sets - |
| POST | `/api/wallet/check-phonepe-status` | InternalPaymentController#phonepe | STATUS: Node sets [400, 500], Java sets - |
| POST | `/api/wallet/confirm-payment` | InternalPaymentController#confirm | STATUS: Node sets [400, 500], Java sets - |
| GET | `/auth/version` | MobileAuthController#version | STATUS: Node sets -, Java sets [500] |
| POST | `/cons/session/accept-query` | ConsultantSessionController#acceptQuery | STATUS: Node sets -, Java sets [500] |
| POST | `/cons/session/call_user_now` | ConsultantSessionExtrasController#call | STATUS: Node sets -, Java sets [500] |
| POST | `/cons/session/generate_and_share_ecommerce_coupon` | ConsultantSessionExtrasController#coupon | STATUS: Node sets -, Java sets [500] |
| POST | `/cons/session/generate_token_1to1` | ConsultantSessionController#token | STATUS: Node sets -, Java sets [500] |
| POST | `/cons/session/start-recording` | ConsultantSessionController#startRecording | STATUS: Node sets [400], Java sets [400, 500] |
| POST | `/cons/session/stop-recording` | ConsultantSessionController#stopRecording | STATUS: Node sets -, Java sets [500] |
| GET | `/health` | HealthController#health | STATUS: Node sets [500], Java sets - |
| POST | `/notification-open-routes/consultation-follow-up-message` | NotificationOpenController#consultationFollowUp | STATUS: Node sets [400], Java sets - |
| POST | `/payment/internal/check-paytm-status` | InternalPaymentController#paytm | STATUS: Node sets [400, 500], Java sets - |
| POST | `/payment/internal/check-phonepe-status` | InternalPaymentController#phonepe | STATUS: Node sets [400, 500], Java sets - |
| POST | `/payment/internal/confirm-payment` | InternalPaymentController#confirm | STATUS: Node sets [400, 500], Java sets - |
| GET | `/updates/checksum/{}` | UpdatesOperationsController#checksum | STATUS: Node sets [400, 404, 500], Java sets [500] |
| POST | `/updates/generate-manifest` | UpdatesOperationsController#generate | STATUS: Node sets [400, 500], Java sets [500] |
| GET | `/updates/index.android.bundle` | UpdatesOperationsController#android | STATUS: Node sets [404, 500], Java sets [500] |
| GET | `/updates/index.ios.bundle` | UpdatesOperationsController#ios | STATUS: Node sets [404, 500], Java sets [500] |
| GET | `/updates/manifest.json` | UpdatesController#manifest | STATUS: Node sets [404, 500], Java sets [500] |
| GET | `/updates/theme/manifest.json` | UpdatesOperationsController#themeManifest | STATUS: Node sets [404, 500], Java sets [500] |
| GET | `/updates/theme/theme.json` | UpdatesOperationsController#theme | STATUS: Node sets [404, 500], Java sets [500] |
| POST | `/updates/theme/upload` | UpdatesOperationsController#uploadTheme | STATUS: Node sets [400, 500], Java sets [500] |
| POST | `/updates/upload-android-bundle` | UpdatesOperationsController#uploadAndroid | STATUS: Node sets [400, 500], Java sets [500] |
| POST | `/updates/upload-ios-bundle` | UpdatesOperationsController#uploadIos | STATUS: Node sets [400, 500], Java sets [500] |
| GET | `/user/available_balance` | UserController#availableBalance | STATUS: Node sets [500], Java sets - |
| GET | `/user/consultant_details` | UserDiscoveryController#consultantDetails | STATUS: Node sets [500], Java sets - |
| GET | `/user/coupon` | UserReadsController#coupon | STATUS: Node sets [500], Java sets - |
| POST | `/user/follow` | SocialController#follow | STATUS: Node sets [500], Java sets - |
| GET | `/user/guide_me` | UserReadsController#guideMe | STATUS: Node sets [500], Java sets - |
| PUT | `/user/live_like` | SocialController#liveLike | STATUS: Node sets [500], Java sets - |
| GET | `/user/membership` | UserReadsController#membership | STATUS: Node sets [500], Java sets - |
| GET | `/user/session/waitlist-status` | UserSessionController#waitlistStatus | STATUS: Node sets [401], Java sets - |
| GET | `/user/strings_per_service` | UserReadsController#stringsPerService | STATUS: Node sets [500], Java sets - |
| PUT | `/user/update` | UserController#update | STATUS: Node sets [500], Java sets - |
| GET | `/user/wallet/pending-purchase` | UserWalletController#pendingPurchase | STATUS: Node sets [500], Java sets - |
| PUT | `/v1/cons/check_mobile_email` | ConsultantSelfServiceController#checkMobileEmail | STATUS: Node sets [500], Java sets - |
| PUT | `/v1/cons/education` | ConsultantSelfServiceController#educationJson | STATUS: Node sets [500], Java sets - |
| GET | `/v1/cons/notice_board` | ConsultantSelfServiceController#notices | STATUS: Node sets [500], Java sets - |
| GET | `/v1/cons/notice_board/details` | ConsultantSelfServiceController#noticeDetails | STATUS: Node sets [500], Java sets - |
| GET | `/v1/cons/toggle` | ConsultantSelfServiceController#toggle | STATUS: Node sets [500], Java sets - |
| PUT | `/v1/cons/update` | ConsultantSelfServiceController#updateJson | STATUS: Node sets [500], Java sets - |
| POST | `/v1/cons/website_top_consultant_list` | ConsultantLegacyController#websiteTopConsultants | STATUS: Node sets [500], Java sets - |
| POST | `/v1/kundali/add` | KundaliController#add | STATUS: Node sets [500], Java sets - |
| POST | `/v1/meta/purchase-event` | MetaController#purchaseEvent | STATUS: Node sets [400, 404, 500], Java sets - |
| POST | `/v1/offers/active` | OfferController#getActiveOffer | STATUS: Node sets -, Java sets [400, 500] |
| POST | `/v1/offers/consume` | OfferController#consumeOffer | STATUS: Node sets -, Java sets [400, 500] |
| POST | `/v1/offers/eligible` | OfferController#getEligibleOffers | STATUS: Node sets -, Java sets [400, 500] |
| POST | `/v1/offers/remove` | OfferController#removeOffer | STATUS: Node sets -, Java sets [400, 500] |
| POST | `/v1/offers/shown` | OfferController#markOfferShown | STATUS: Node sets -, Java sets [400, 500] |
| POST | `/v1/offers/v2/apply-coupon` | OfferController#applyCoupon | STATUS: Node sets -, Java sets [400] |
| POST | `/v1/offers/v2/validate-coupon` | OfferController#validateCoupon | STATUS: Node sets -, Java sets [400] |
| GET | `/v1/payment/active-gateways` | PaymentGatewayController#activeGateways | STATUS: Node sets [500], Java sets - |
| GET | `/v1/support/bot/queries` | SupportBotController#queries | STATUS: Node sets [400], Java sets - |
| GET | `/v1/support/bot/subcategories` | SupportBotController#subcategories | STATUS: Node sets [400], Java sets - |
| GET | `/v1/support/catalog` | SupportBotController#catalog | STATUS: Node sets [304, 500], Java sets [304] |
| POST | `/v1/support/queries/{}/check` | SupportBotController#check | STATUS: Node sets [404, 500], Java sets [500] |
| GET | `/v1/user/available_balance` | UserController#availableBalance | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/consultant_details` | UserDiscoveryController#consultantDetails | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/coupon` | UserReadsController#coupon | STATUS: Node sets [500], Java sets - |
| POST | `/v1/user/follow` | SocialController#follow | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/guide_me` | UserReadsController#guideMe | STATUS: Node sets [500], Java sets - |
| PUT | `/v1/user/live_like` | SocialController#liveLike | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/membership` | UserReadsController#membership | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/session/waitlist-status` | UserSessionController#waitlistStatus | STATUS: Node sets [401], Java sets - |
| GET | `/v1/user/strings_per_service` | UserReadsController#stringsPerService | STATUS: Node sets [500], Java sets - |
| PUT | `/v1/user/update` | UserController#update | STATUS: Node sets [500], Java sets - |
| GET | `/v1/user/wallet/pending-purchase` | UserWalletController#pendingPurchase | STATUS: Node sets [500], Java sets - |
| GET | `/waitlist/add` | WaitlistDebugController#add | STATUS: Node sets [500], Java sets - |
| GET | `/waitlist/consultant-list` | WaitlistDebugController#consultantList | STATUS: Node sets [500], Java sets - |
| GET | `/waitlist/user-list` | WaitlistDebugController#userList | STATUS: Node sets [500], Java sets - |
| POST | `/webhook/shiprocket` | EcommerceShippingNoticeController#receive | STATUS: Node sets [401], Java sets [401, 503] |

## DRIFT findings (86)

| Method | Path | Java handler | Detail |
|---|---|---|---|
| POST | `/admin/ecommerce/banner` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/banner` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/category` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/category` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/coupon` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/coupon` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| GET | `/admin/ecommerce/list` | EcommerceAdminController#listRequest | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/offer` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/offer` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/order/cancel` | EcommerceCancelController#cancel | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/product` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/product` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/review` | EcommerceAdminController#create | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/review` | EcommerceAdminController#update | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/shiprocket/assign-awb` | EcommerceShipmentController#awb | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/shiprocket/create` | EcommerceShipmentController#create | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/shiprocket/pickup` | EcommerceShipmentController#pickup | DRIFT: NEW-after-port |
| POST | `/admin/ecommerce/shiprocket/sync` | EcommerceShipmentController#sync | DRIFT: NEW-after-port |
| PUT | `/admin/ecommerce/status` | EcommerceAdminController#statusJson | DRIFT: NEW-after-port |
| DELETE | `/admin/ecommerce/{}/{}` | EcommerceAdminController#remove | DRIFT: NEW-after-port |
| POST | `/admin/v1/coupons-v2` | AdminCouponsV2Controller#create | DRIFT: CHANGED-after-port |
| PUT | `/admin/v1/coupons-v2/{}` | AdminCouponsV2Controller#update | DRIFT: CHANGED-after-port |
| POST | `/analytics/log-events-batch` | AnalyticsController#batch | DRIFT: CHANGED-after-port |
| POST | `/auth/send-otp` | MobileAuthController#sendOtp | DRIFT: CHANGED-after-port |
| GET | `/cons/availability/online-time` | ConsultantOnlineTimeController#dashboard | DRIFT: NEW-after-port |
| PUT | `/cons/availability/sessions-status` | ConsultantOperationsController#sessionStatus | DRIFT: CHANGED-after-port |
| POST | `/cons/session/accept-query` | ConsultantSessionController#acceptQuery | DRIFT: CHANGED-after-port |
| GET | `/cons/session/active_waitlist` | ConsultantSessionController#active | DRIFT: CHANGED-after-port |
| POST | `/cons/session/call_user_now` | ConsultantSessionExtrasController#call | DRIFT: NEW-after-port |
| POST | `/cons/session/generate_and_share_ecommerce_coupon` | ConsultantSessionExtrasController#coupon | DRIFT: NEW-after-port |
| POST | `/cons/session/generate_token_1to1` | ConsultantSessionController#token | DRIFT: CHANGED-after-port |
| GET | `/cons/session/init` | ConsultantSessionController#initialize | DRIFT: CHANGED-after-port |
| POST | `/cons/session/start-recording` | ConsultantSessionController#startRecording | DRIFT: CHANGED-after-port |
| POST | `/cons/session/stop-recording` | ConsultantSessionController#stopRecording | DRIFT: CHANGED-after-port |
| GET | `/cons/session/waitlist_history` | ConsultantSessionController#history | DRIFT: CHANGED-after-port |
| GET | `/user/cons/available-coupon` | UserConsController#availableCoupon | DRIFT: CHANGED-after-port |
| PUT | `/user/seed/device` | UserSeedController#device | DRIFT: CHANGED-after-port |
| POST | `/user/session/book` | UserSessionController#book | DRIFT: CHANGED-after-port |
| POST | `/user/session/coupon-status` | UserSessionController#couponStatus | DRIFT: CHANGED-after-port |
| POST | `/user/session/create-query` | UserSessionController#createQuery | DRIFT: CHANGED-after-port |
| POST | `/user/session/generate_token_1to1` | UserSessionController#generateToken | DRIFT: CHANGED-after-port |
| GET | `/user/session/today-quick-query` | UserSessionController#todayQuickQuery | DRIFT: CHANGED-after-port |
| GET | `/user/session/waitlist-history` | UserSessionController#waitlistHistory | DRIFT: CHANGED-after-port |
| GET | `/user/session/waitlist-status` | UserSessionController#waitlistStatus | DRIFT: CHANGED-after-port |
| GET | `/v1/cons/bank_request_history` | ConsultantHistoryController#bank | DRIFT: NEW-after-port |
| GET | `/v1/cons/order/follow_ups` | ConsultantHistoryController#followUps | DRIFT: NEW-after-port |
| GET | `/v1/cons/order/history` | ConsultantMobileController#orderHistory | DRIFT: CHANGED-after-port |
| GET | `/v1/cons/pan_request_history` | ConsultantHistoryController#pan | DRIFT: NEW-after-port |
| GET | `/v1/ecommerce/cart` | EcommerceCartController#summary | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/cart/add` | EcommerceCartController#add | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/cart/remove` | EcommerceCartController#remove | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/cart/update` | EcommerceCartController#update | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/coupon/validate` | EcommerceCartController#coupon | DRIFT: NEW-after-port |
| GET | `/v1/ecommerce/orders` | EcommerceHistoryController#list | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/orders` | EcommerceOrderController#create | DRIFT: NEW-after-port |
| GET | `/v1/ecommerce/orders/{}` | EcommerceHistoryController#detail | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/payment/confirm` | EcommerceOnlineController#confirm | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/payment/fail` | EcommerceOnlineController#fail | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/payment/initiate` | EcommerceOnlineController#initiate | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/payment/wallet` | EcommerceWalletController#pay | DRIFT: NEW-after-port |
| GET | `/v1/ecommerce/product/{}` | EcommerceCatalogController#product | DRIFT: NEW-after-port |
| GET | `/v1/ecommerce/storefront` | EcommerceCatalogController#storefront | DRIFT: NEW-after-port |
| POST | `/v1/ecommerce/track` | EcommerceEventController#track | DRIFT: NEW-after-port |
| POST | `/v1/offers/v2/apply-coupon` | OfferController#applyCoupon | DRIFT: NEW-after-port |
| POST | `/v1/payment/confirm/webhook` | PaymentGatewayController#razorpayWebhookBytes | DRIFT: CHANGED-after-port |
| POST | `/v1/payment/phonepe-callback` | PaymentGatewayController#phonePeCallback | DRIFT: CHANGED-after-port |
| GET | `/v1/support/bot/categories` | SupportBotController#categories | DRIFT: NEW-after-port |
| GET | `/v1/support/bot/queries` | SupportBotController#queries | DRIFT: NEW-after-port |
| POST | `/v1/support/bot/raise-ticket` | SupportBotController#ticketJson | DRIFT: NEW-after-port |
| GET | `/v1/support/bot/recent-consultations` | SupportBotController#consultations | DRIFT: NEW-after-port |
| GET | `/v1/support/bot/recent-payments` | SupportBotController#payments | DRIFT: NEW-after-port |
| GET | `/v1/support/bot/subcategories` | SupportBotController#subcategories | DRIFT: NEW-after-port |
| GET | `/v1/support/catalog` | SupportBotController#catalog | DRIFT: NEW-after-port |
| POST | `/v1/support/chat_send` | SupportController#chatSend | DRIFT: CHANGED-after-port |
| GET | `/v1/support/i18n` | SupportController#i18n | DRIFT: CHANGED-after-port |
| POST | `/v1/support/queries/{}/check` | SupportBotController#check | DRIFT: NEW-after-port |
| GET | `/v1/user/cons/available-coupon` | UserConsController#availableCoupon | DRIFT: CHANGED-after-port |
| PUT | `/v1/user/seed/device` | UserSeedController#device | DRIFT: CHANGED-after-port |
| POST | `/v1/user/session/book` | UserSessionController#book | DRIFT: CHANGED-after-port |
| POST | `/v1/user/session/coupon-status` | UserSessionController#couponStatus | DRIFT: CHANGED-after-port |
| POST | `/v1/user/session/create-query` | UserSessionController#createQuery | DRIFT: CHANGED-after-port |
| POST | `/v1/user/session/generate_token_1to1` | UserSessionController#generateToken | DRIFT: CHANGED-after-port |
| GET | `/v1/user/session/today-quick-query` | UserSessionController#todayQuickQuery | DRIFT: CHANGED-after-port |
| GET | `/v1/user/session/waitlist-history` | UserSessionController#waitlistHistory | DRIFT: CHANGED-after-port |
| GET | `/v1/user/session/waitlist-status` | UserSessionController#waitlistStatus | DRIFT: CHANGED-after-port |
| POST | `/webhook/shiprocket` | EcommerceShippingNoticeController#receive | DRIFT: NEW-after-port |

## Java routes with no Node route (9)

`ANY /v2/webhook/exotel/call-status`, `GET /v2/example/whoami`, `GET /v2/v1/payment/paytm-callback`, `POST /v2/auth/device/register`, `POST /v2/example/echo`, `POST /v2/internal/calls/initiate`, `POST /v2/v1/payment/paytm-callback`, `POST /v2/webhook/delivery-events`, `PUT /v2/v1/cons/phone_update`

## Cron jobs (Node utils/functions/jobs.js)

| Node job | Schedule | Same name in Java |
|---|---|---|
| `consultant-availability-status-reset` | `*/5 * * * *` | yes (LegacyCronScheduler.java) |
| `consultant-next-available-time-notifier` | `*/5 * * * *` | yes (LegacyCronScheduler.java) |
| `detect-app-uninstalls` | `0 2 * * *` | yes (LegacyCronScheduler.java) |
| `disable-expired-recharge-offers` | `*/5 * * * *` | yes (CronScheduler.java) |
| `every-24-hours-ops` | `0 0 * * *` | yes (LegacyCronScheduler.java) |
| `every-month-end-ops` | `0 0 L * *` | yes (LegacyCronScheduler.java) |
| `pending-meta-purchase-worker` | `*/5 * * * *` | **no** |
| `send-free-consult-completed-users-to-pabbly` | `30 6 * * *` | yes (LegacyCronScheduler.java) |
| `send-free-consult-completed-users-to-pabbly-evening` | `30 13 * * *` | yes (LegacyCronScheduler.java) |
| `session-book-notify` | `*/5 * * * *` | yes (LegacyCronScheduler.java) |
| `update-consultant-daily-stats` | `30 21 * * *` | yes (LegacyCronScheduler.java) |
| `update-consultant-weekly-stats` | `30 21 * * 0` | yes (LegacyCronScheduler.java) |
| `user-first-consult-done-but-second-not-taken-after-6-hours` | `0 */6 * * *` | yes (LegacyCronScheduler.java) |
| `user-registered-last-6-hours-not-taken-consultation` | `0 */6 * * *` | yes (LegacyCronScheduler.java) |
| `whatsapp-ai-sensy` | `0 * * * *` | yes (LegacyCronScheduler.java) |

## BullMQ queues (Node)

| Queue | Referenced by name in Java |
|---|---|
| `call-completion` | no |
| `callback-registery-queue` | no |
| `live-event-timer-queue` | no |
| `notificationQueue` | no |
| `query-distribution-queue` | no |
| `timer-queue` | no |

## Collections

Node models/collections: 131. Java collection constants: 130.

**Java collection names no Node model produces (typo or pluralisation risk):** `admin_read_trackings`, `chats`, `java_booking_claims`, `java_call_terminals`, `java_call_timers`, `java_consultant_profile_claims`, `java_consultant_statistics_runs`, `java_coupon_counters`, `java_direct_call_claims`, `java_exotel_submissions`, `java_integration_outbox`, `java_live_event_timers`, `java_media_reconciliation`, `java_payment_receipt_counters`, `java_payment_receipts`, `java_payout_claims`, `java_recharge_extensions`, `java_support_ticket_claims`, `java_task_reminders`

**Node collections Java never references:** `activity_logs`, `community_user_join_dates`, `ecommerce_banners`, `ecommerce_carts`, `ecommerce_categories`, `ecommerce_events`, `ecommerce_offers`, `ecommerce_orders`, `ecommerce_payment_intents`, `ecommerce_products`, `ecommerce_reviews`, `i18n_languages`, `logs`, `messages`, `notification_push_claims`, `notification_reminders_delivires`, `notification_trackings`, `notificationtemplates`, `quick_query_one_days`, `useractivities`
