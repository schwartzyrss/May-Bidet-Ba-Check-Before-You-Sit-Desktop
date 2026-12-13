package ph.maybidetba;

import ph.maybidetba.config.AppPreferences;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.config.SessionContext;
import ph.maybidetba.dao.AuditLogDao;
import ph.maybidetba.dao.FavoriteDao;
import ph.maybidetba.dao.RestroomDao;
import ph.maybidetba.dao.ReviewDao;
import ph.maybidetba.dao.SourcePostDao;
import ph.maybidetba.dao.StatusReportDao;
import ph.maybidetba.dao.UserDao;
import ph.maybidetba.dao.VenueDao;
import ph.maybidetba.service.AuthService;
import ph.maybidetba.service.CardExportService;
import ph.maybidetba.service.DataManagerService;
import ph.maybidetba.service.DemoSeedService;
import ph.maybidetba.service.ModerationService;
import ph.maybidetba.service.PdfGuideService;
import ph.maybidetba.service.RestroomService;
import ph.maybidetba.service.SupabaseAuthService;
import ph.maybidetba.service.SupabaseSyncService;

public class AppContext {

    private final DatabaseManager databaseManager;
    private final UserDao userDao;
    private final VenueDao venueDao;
    private final RestroomDao restroomDao;
    private final ReviewDao reviewDao;
    private final StatusReportDao statusReportDao;
    private final AuditLogDao auditLogDao;
    private final FavoriteDao favoriteDao;
    private final SourcePostDao sourcePostDao;

    private final AppPreferences appPreferences;
    private final SessionContext sessionContext;
    private final AuthService authService;
    private final RestroomService restroomService;
    private final ModerationService moderationService;
    private final CardExportService cardExportService;
    private final PdfGuideService pdfGuideService;
    private final DataManagerService dataManagerService;
    private final DemoSeedService demoSeedService;
    private final SupabaseAuthService supabaseAuthService;
    private final SupabaseSyncService supabaseSyncService;

    public AppContext(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.userDao = new UserDao(databaseManager);
        this.venueDao = new VenueDao(databaseManager);
        this.restroomDao = new RestroomDao(databaseManager);
        this.reviewDao = new ReviewDao(databaseManager);
        this.statusReportDao = new StatusReportDao(databaseManager);
        this.auditLogDao = new AuditLogDao(databaseManager);
        this.favoriteDao = new FavoriteDao(databaseManager);
        this.sourcePostDao = new SourcePostDao(databaseManager);

        this.appPreferences = new AppPreferences();
        this.sessionContext = new SessionContext();
        this.authService = new AuthService(userDao, auditLogDao);
        this.restroomService = new RestroomService(venueDao, restroomDao, reviewDao, auditLogDao);
        this.moderationService = new ModerationService(restroomDao, statusReportDao, auditLogDao);
        this.cardExportService = new CardExportService();
        this.pdfGuideService = new PdfGuideService();
        this.dataManagerService = new DataManagerService(databaseManager);
        this.demoSeedService = new DemoSeedService(restroomService, moderationService, restroomDao, userDao);
        this.supabaseAuthService = new SupabaseAuthService(appPreferences);
        this.supabaseSyncService = new SupabaseSyncService(
                venueDao, restroomDao, reviewDao, statusReportDao, favoriteDao,
                sourcePostDao, userDao, auditLogDao, appPreferences);
        this.authService.setAppPreferences(this.appPreferences);
        this.authService.setSupabaseAuthService(this.supabaseAuthService);
        this.authService.setSupabaseSyncService(this.supabaseSyncService);
        this.restroomService.setSupabaseSyncService(this.supabaseSyncService);
        this.moderationService.setSupabaseSyncService(this.supabaseSyncService);
    }

    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public UserDao getUserDao() { return userDao; }
    public VenueDao getVenueDao() { return venueDao; }
    public RestroomDao getRestroomDao() { return restroomDao; }
    public ReviewDao getReviewDao() { return reviewDao; }
    public StatusReportDao getStatusReportDao() { return statusReportDao; }
    public AuditLogDao getAuditLogDao() { return auditLogDao; }
    public FavoriteDao getFavoriteDao() { return favoriteDao; }
    public SourcePostDao getSourcePostDao() { return sourcePostDao; }
    public AppPreferences getAppPreferences() { return appPreferences; }
    public SessionContext getSessionContext() { return sessionContext; }
    public AuthService getAuthService() { return authService; }
    public RestroomService getRestroomService() { return restroomService; }
    public ModerationService getModerationService() { return moderationService; }
    public CardExportService getCardExportService() { return cardExportService; }
    public PdfGuideService getPdfGuideService() { return pdfGuideService; }
    public DataManagerService getDataManagerService() { return dataManagerService; }
    public DemoSeedService getDemoSeedService() { return demoSeedService; }
    public SupabaseAuthService getSupabaseAuthService() { return supabaseAuthService; }
    public SupabaseSyncService getSupabaseSyncService() { return supabaseSyncService; }
}
