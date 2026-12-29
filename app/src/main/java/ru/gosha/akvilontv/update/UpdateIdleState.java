package ru.gosha.akvilontv.update;
/** Explicit independent gating signals from MainActivity; false or absent rejects. */
public final class UpdateIdleState {
 public static boolean allowed(boolean ordinaryActivity,boolean foreground,boolean notFinishing,boolean screenOn,
 boolean noProfileSwitch,boolean noReset,boolean ownOrNoMaintenance,boolean noGridHandoff,boolean noDemoNotice,
 boolean noActiveLease,boolean noUnresolvedGuard,boolean noCatalogueWork,boolean noPreviewWork,
 boolean noMultiGrid,boolean noPoolWork,boolean noDirectWork){
 return ordinaryActivity&&foreground&&notFinishing&&screenOn&&noProfileSwitch&&noReset&&ownOrNoMaintenance&&noGridHandoff&&noDemoNotice&&noActiveLease&&noUnresolvedGuard&&noCatalogueWork&&noPreviewWork&&noMultiGrid&&noPoolWork&&noDirectWork;
 }
}
