; fixtures.m sha256: 04c56564fe17633b8a5514f71b99bdc008545197a35f5ef73e4b1b3f8df53068 ir sha256: 83521a1b834c1887d8601ec72ce06cc742e7dbfdc77c487f9fda3d15c89f3aa0
; ModuleID = 'fixtures.m'
source_filename = "fixtures.m"
target datalayout = "e-m:o-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-n32:64-S128-Fn32"
target triple = "arm64-apple-ios15.0.0"

%struct._objc_cache = type opaque
%struct._class_t = type { ptr, ptr, ptr, ptr, ptr }
%struct._class_ro_t = type { i32, i32, i32, ptr, ptr, ptr, ptr, ptr, ptr, ptr }
%struct._objc_method = type { ptr, ptr, ptr }
%struct._opaque_pthread_mutex_t = type { i64, [56 x i8] }
%struct.__NSConstantString_tag = type { ptr, i32, ptr, i64 }
%struct._objc_typeinfo = type { ptr, ptr, ptr }
%struct.dispatch_queue_s = type opaque
%struct.ThreadLocalData = type { i64, i32, i32 }
%struct._objc_super = type { ptr, ptr }
%struct.obj__fix_Box = type { ptr, i32 }

@_objc_empty_cache = external global %struct._objc_cache
@"OBJC_METACLASS_$_NSObject" = external global %struct._class_t
@"OBJC_METACLASS_$_UIView" = external global %struct._class_t
@OBJC_CLASS_NAME_ = private unnamed_addr constant [8 x i8] c"FixView\00", section "__TEXT,__objc_classname,cstring_literals", align 1
@"_OBJC_METACLASS_RO_$_FixView" = internal global %struct._class_ro_t { i32 1, i32 40, i32 40, ptr null, ptr @OBJC_CLASS_NAME_, ptr null, ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_METACLASS_$_FixView" = global %struct._class_t { ptr @"OBJC_METACLASS_$_NSObject", ptr @"OBJC_METACLASS_$_UIView", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_METACLASS_RO_$_FixView" }, section "__DATA, __objc_data", align 8
@"OBJC_CLASS_$_UIView" = external global %struct._class_t
@OBJC_METH_VAR_NAME_ = private unnamed_addr constant [6 x i8] c"paint\00", section "__TEXT,__objc_methname,cstring_literals", align 1
@OBJC_METH_VAR_TYPE_ = private unnamed_addr constant [8 x i8] c"v16@0:8\00", section "__TEXT,__objc_methtype,cstring_literals", align 1
@"_OBJC_$_INSTANCE_METHODS_FixView" = internal global { i32, i32, [1 x %struct._objc_method] } { i32 24, i32 1, [1 x %struct._objc_method] [%struct._objc_method { ptr @OBJC_METH_VAR_NAME_, ptr @OBJC_METH_VAR_TYPE_, ptr @"\01-[FixView paint]" }] }, section "__DATA, __objc_const", align 8
@"_OBJC_CLASS_RO_$_FixView" = internal global %struct._class_ro_t { i32 0, i32 8, i32 8, ptr null, ptr @OBJC_CLASS_NAME_, ptr @"_OBJC_$_INSTANCE_METHODS_FixView", ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_CLASS_$_FixView" = global %struct._class_t { ptr @"OBJC_METACLASS_$_FixView", ptr @"OBJC_CLASS_$_UIView", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_CLASS_RO_$_FixView" }, section "__DATA, __objc_data", align 8
@sem = internal global ptr null, align 8
@heldMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@javaMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@"OBJC_CLASS_$_UIApplication" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_" = internal global ptr @"OBJC_CLASS_$_UIApplication", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@"OBJC_CLASS_$_NSThread" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.1" = internal global ptr @"OBJC_CLASS_$_NSThread", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@cn1MainQueueSpecificKey = internal global i8 0, align 1
@_NSConcreteStackBlock = external global ptr
@.str = private unnamed_addr constant [6 x i8] c"v8@?0\00", align 1
@"__block_descriptor_40_e8_32o_e5_v8\01?0l" = linkonce_odr hidden unnamed_addr constant { i64, i64, ptr, ptr, ptr, i64 } { i64 0, i64 40, ptr @__copy_helper_block_e8_32o, ptr @__destroy_helper_block_e8_32o, ptr @.str, i64 256 }, align 8
@"OBJC_CLASS_$_UIColor" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.2" = internal global ptr @"OBJC_CLASS_$_UIColor", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@"OBJC_CLASS_$_UIImage" = external global %struct._class_t
@"OBJC_CLASSLIST_REFERENCES_$_.3" = internal global ptr @"OBJC_CLASS_$_UIImage", section "__DATA,__objc_classrefs,regular,no_dead_strip", align 8
@__CFConstantStringClassReference = external global [0 x i32]
@.str.4 = private unnamed_addr constant [2 x i8] c"x\00", section "__TEXT,__cstring,cstring_literals", align 1
@_unnamed_cfstring_ = private global %struct.__NSConstantString_tag { ptr @__CFConstantStringClassReference, i32 1992, ptr @.str.4, i64 1 }, section "__DATA,__cfstring", align 8 #0
@otherFlag = internal global i32 0, align 4
@quietMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@quietCount = internal global i32 0, align 4
@OBJC_CLASS_NAME_.5 = private unnamed_addr constant [8 x i8] c"FixBase\00", section "__TEXT,__objc_classname,cstring_literals", align 1
@"_OBJC_METACLASS_RO_$_FixBase" = internal global %struct._class_ro_t { i32 1, i32 40, i32 40, ptr null, ptr @OBJC_CLASS_NAME_.5, ptr null, ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_METACLASS_$_FixBase" = global %struct._class_t { ptr @"OBJC_METACLASS_$_NSObject", ptr @"OBJC_METACLASS_$_NSObject", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_METACLASS_RO_$_FixBase" }, section "__DATA, __objc_data", align 8
@"OBJC_CLASS_$_NSObject" = external global %struct._class_t
@OBJC_METH_VAR_NAME_.6 = private unnamed_addr constant [6 x i8] c"block\00", section "__TEXT,__objc_methname,cstring_literals", align 1
@"_OBJC_$_INSTANCE_METHODS_FixBase" = internal global { i32, i32, [1 x %struct._objc_method] } { i32 24, i32 1, [1 x %struct._objc_method] [%struct._objc_method { ptr @OBJC_METH_VAR_NAME_.6, ptr @OBJC_METH_VAR_TYPE_, ptr @"\01-[FixBase block]" }] }, section "__DATA, __objc_const", align 8
@"_OBJC_CLASS_RO_$_FixBase" = internal global %struct._class_ro_t { i32 0, i32 8, i32 8, ptr null, ptr @OBJC_CLASS_NAME_.5, ptr @"_OBJC_$_INSTANCE_METHODS_FixBase", ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_CLASS_$_FixBase" = global %struct._class_t { ptr @"OBJC_METACLASS_$_FixBase", ptr @"OBJC_CLASS_$_NSObject", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_CLASS_RO_$_FixBase" }, section "__DATA, __objc_data", align 8
@"OBJC_CLASS_$_FixSub" = global %struct._class_t { ptr @"OBJC_METACLASS_$_FixSub", ptr @"OBJC_CLASS_$_FixBase", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_CLASS_RO_$_FixSub" }, section "__DATA, __objc_data", align 8
@"OBJC_CLASSLIST_SUP_REFS_$_" = private global ptr @"OBJC_CLASS_$_FixSub", section "__DATA,__objc_superrefs,regular,no_dead_strip", align 8
@OBJC_SELECTOR_REFERENCES_ = internal externally_initialized global ptr @OBJC_METH_VAR_NAME_.6, section "__DATA,__objc_selrefs,literal_pointers,no_dead_strip", align 8
@OBJC_CLASS_NAME_.7 = private unnamed_addr constant [7 x i8] c"FixSub\00", section "__TEXT,__objc_classname,cstring_literals", align 1
@"_OBJC_METACLASS_RO_$_FixSub" = internal global %struct._class_ro_t { i32 1, i32 40, i32 40, ptr null, ptr @OBJC_CLASS_NAME_.7, ptr null, ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@"OBJC_METACLASS_$_FixSub" = global %struct._class_t { ptr @"OBJC_METACLASS_$_NSObject", ptr @"OBJC_METACLASS_$_FixBase", ptr @_objc_empty_cache, ptr null, ptr @"_OBJC_METACLASS_RO_$_FixSub" }, section "__DATA, __objc_data", align 8
@"_OBJC_$_INSTANCE_METHODS_FixSub" = internal global { i32, i32, [1 x %struct._objc_method] } { i32 24, i32 1, [1 x %struct._objc_method] [%struct._objc_method { ptr @OBJC_METH_VAR_NAME_.6, ptr @OBJC_METH_VAR_TYPE_, ptr @"\01-[FixSub block]" }] }, section "__DATA, __objc_const", align 8
@"_OBJC_CLASS_RO_$_FixSub" = internal global %struct._class_ro_t { i32 0, i32 8, i32 8, ptr null, ptr @OBJC_CLASS_NAME_.7, ptr @"_OBJC_$_INSTANCE_METHODS_FixSub", ptr null, ptr null, ptr null, ptr null }, section "__DATA, __objc_const", align 8
@nsl = internal global ptr null, align 8
@OBJC_METH_VAR_NAME_.8 = private unnamed_addr constant [12 x i8] c"description\00", section "__TEXT,__objc_methname,cstring_literals", align 1
@OBJC_SELECTOR_REFERENCES_.9 = internal externally_initialized global ptr @OBJC_METH_VAR_NAME_.8, section "__DATA,__objc_selrefs,literal_pointers,no_dead_strip", align 8
@com_codename1_Fix_onceWait__.once = internal global i64 0, align 8
@"__block_descriptor_32_e5_v8\01?0l" = linkonce_odr hidden unnamed_addr constant { i64, i64, ptr, ptr } { i64 0, i64 32, ptr @.str, ptr null }, align 8
@_NSConcreteGlobalBlock = external global ptr
@__block_literal_global = internal constant { ptr, i32, i32, ptr, ptr } { ptr @_NSConcreteGlobalBlock, i32 1342177280, i32 0, ptr @__com_codename1_Fix_onceWait___block_invoke, ptr @"__block_descriptor_32_e5_v8\01?0l" }, align 8 #0
@.str.10 = private unnamed_addr constant [16 x i8] c"v32@?0@8Q16^B24\00", align 1
@OBJC_LAYOUT_BITMAP_ = private unnamed_addr constant [1 x i8] zeroinitializer, section "__TEXT,__cstring,cstring_literals", align 1
@"__block_descriptor_40_e15_v32\01?0\018Q16^B24l" = linkonce_odr hidden unnamed_addr constant { i64, i64, ptr, ptr } { i64 0, i64 40, ptr @.str.10, ptr @OBJC_LAYOUT_BITMAP_ }, align 8
@__block_literal_global.11 = internal constant { ptr, i32, i32, ptr, ptr } { ptr @_NSConcreteGlobalBlock, i32 1342177280, i32 0, ptr @__com_codename1_Fix_asyncBlock___block_invoke, ptr @"__block_descriptor_32_e5_v8\01?0l" }, align 8 #0
@OBJC_EHTYPE_id = external global %struct._objc_typeinfo
@outerMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@deepMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@.str.12 = private unnamed_addr constant [3 x i8] c"/x\00", section "__TEXT,__cstring,cstring_literals", align 1
@_unnamed_cfstring_.13 = private global %struct.__NSConstantString_tag { ptr @__CFConstantStringClassReference, i32 1992, ptr @.str.12, i64 2 }, section "__DATA,__cfstring", align 8 #0
@mainHeldMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@resumeHeldMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@resumeAfterMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@_dispatch_main_q = external global %struct.dispatch_queue_s, align 1
@recMutex = internal global %struct._opaque_pthread_mutex_t zeroinitializer, align 8
@recWaitMutex = internal global %struct._opaque_pthread_mutex_t { i64 850045863, [56 x i8] zeroinitializer }, align 8
@"OBJC_LABEL_CLASS_$" = private global [3 x ptr] [ptr @"OBJC_CLASS_$_FixView", ptr @"OBJC_CLASS_$_FixBase", ptr @"OBJC_CLASS_$_FixSub"], section "__DATA,__objc_classlist,regular,no_dead_strip", align 8
@llvm.compiler.used = appending global [19 x ptr] [ptr @OBJC_CLASS_NAME_, ptr @OBJC_METH_VAR_NAME_, ptr @OBJC_METH_VAR_TYPE_, ptr @"_OBJC_$_INSTANCE_METHODS_FixView", ptr @"OBJC_CLASSLIST_REFERENCES_$_", ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", ptr @"OBJC_CLASSLIST_REFERENCES_$_.2", ptr @"OBJC_CLASSLIST_REFERENCES_$_.3", ptr @OBJC_CLASS_NAME_.5, ptr @OBJC_METH_VAR_NAME_.6, ptr @"_OBJC_$_INSTANCE_METHODS_FixBase", ptr @"OBJC_CLASSLIST_SUP_REFS_$_", ptr @OBJC_SELECTOR_REFERENCES_, ptr @OBJC_CLASS_NAME_.7, ptr @"_OBJC_$_INSTANCE_METHODS_FixSub", ptr @OBJC_METH_VAR_NAME_.8, ptr @OBJC_SELECTOR_REFERENCES_.9, ptr @OBJC_LAYOUT_BITMAP_, ptr @"OBJC_LABEL_CLASS_$"], section "llvm.metadata"

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @"\01-[FixView paint]"(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr %3, align 8
  call void @"objc_msgSend$setNeedsDisplay"(ptr noundef %5, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$setNeedsDisplay"(ptr, ptr, ...)

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define void @com_codename1_Fix_waitActive__() #2 {
  %1 = load ptr, ptr @sem, align 8
  %2 = call i64 @dispatch_semaphore_wait(ptr noundef %1, i64 noundef -1) #11
  ret void
}

; Function Attrs: nounwind
declare i64 @dispatch_semaphore_wait(ptr noundef, i64 noundef) #3

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_waitParked__() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call ptr @getThreadLocalData()
  store ptr %3, ptr %1, align 8
  %4 = load ptr, ptr %1, align 8
  %5 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %4, i32 0, i32 2
  store i32 0, ptr %2, align 4
  %6 = load i32, ptr %2, align 4
  store atomic i32 %6, ptr %5 release, align 4
  %7 = load ptr, ptr @sem, align 8
  %8 = call i64 @dispatch_semaphore_wait(ptr noundef %7, i64 noundef -1) #11
  br label %9

9:                                                ; preds = %14, %0
  %10 = load ptr, ptr %1, align 8
  %11 = call i32 @cn1GcTryResumeActive(ptr noundef %10)
  %12 = icmp ne i32 %11, 0
  %13 = xor i1 %12, true
  br i1 %13, label %14, label %15

14:                                               ; preds = %9
  br label %9, !llvm.loop !12

15:                                               ; preds = %9
  ret void
}

declare ptr @getThreadLocalData() #4

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define internal i32 @cn1GcTryResumeActive(ptr noundef %0) #2 {
  %2 = alloca ptr, align 8
  %3 = alloca i32, align 4
  store ptr %0, ptr %2, align 8
  %4 = load ptr, ptr %2, align 8
  %5 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %4, i32 0, i32 2
  store i32 1, ptr %3, align 4
  %6 = load i32, ptr %3, align 4
  store atomic i32 %6, ptr %5 seq_cst, align 4
  ret i32 1
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_holder__() #1 {
  call void @holderWaits()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @holderWaits() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call i32 @pthread_mutex_lock(ptr noundef @heldMutex)
  %4 = call ptr @getThreadLocalData()
  store ptr %4, ptr %1, align 8
  %5 = load ptr, ptr %1, align 8
  %6 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %5, i32 0, i32 2
  store i32 0, ptr %2, align 4
  %7 = load i32, ptr %2, align 4
  store atomic i32 %7, ptr %6 release, align 4
  %8 = load ptr, ptr @sem, align 8
  %9 = call i64 @dispatch_semaphore_wait(ptr noundef %8, i64 noundef -1) #11
  br label %10

10:                                               ; preds = %15, %0
  %11 = load ptr, ptr %1, align 8
  %12 = call i32 @cn1GcTryResumeActive(ptr noundef %11)
  %13 = icmp ne i32 %12, 0
  %14 = xor i1 %13, true
  br i1 %14, label %15, label %16

15:                                               ; preds = %10
  br label %10, !llvm.loop !14

16:                                               ; preds = %10
  %17 = call i32 @pthread_mutex_unlock(ptr noundef @heldMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_contender__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @heldMutex)
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @heldMutex)
  ret void
}

declare i32 @pthread_mutex_lock(ptr noundef) #4

declare i32 @pthread_mutex_unlock(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_javaUnderLock__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = call i32 @pthread_mutex_lock(ptr noundef @javaMutex)
  %4 = load ptr, ptr %2, align 8
  call void @com_codename1_Java_callback__(ptr noundef %4)
  %5 = call i32 @pthread_mutex_unlock(ptr noundef @javaMutex)
  ret void
}

declare void @com_codename1_Java_callback__(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_uikitDirect__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$paint"(ptr noundef %3, ptr noundef undef)
  %4 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_", align 8
  %5 = call ptr @"objc_msgSend$sharedApplication"(ptr noundef %4, ptr noundef undef)
  %6 = call ptr @"objc_msgSend$keyWindow"(ptr noundef %5, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$paint"(ptr, ptr, ...)

declare ptr @"objc_msgSend$sharedApplication"(ptr, ptr, ...)

declare ptr @"objc_msgSend$keyWindow"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_uikitGuarded__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca <{ ptr, i32, i32, ptr, ptr, ptr }>, align 8
  store ptr %0, ptr %2, align 8
  %4 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %5 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %4, ptr noundef undef)
  br i1 %5, label %9, label %6

6:                                                ; preds = %1
  %7 = call ptr @dispatch_get_specific(ptr noundef @cn1MainQueueSpecificKey) #12
  %8 = icmp ne ptr %7, null
  br i1 %8, label %9, label %13

9:                                                ; preds = %6, %1
  %10 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$paint"(ptr noundef %10, ptr noundef undef)
  %11 = load ptr, ptr @sem, align 8
  %12 = call i64 @dispatch_semaphore_wait(ptr noundef %11, i64 noundef -1) #11
  br label %13

13:                                               ; preds = %9, %6
  %14 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %15 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %14, ptr noundef undef)
  br i1 %15, label %24, label %16

16:                                               ; preds = %13
  %17 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 0
  store ptr @_NSConcreteStackBlock, ptr %17, align 8
  %18 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 1
  store i32 -1040187392, ptr %18, align 8
  %19 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 2
  store i32 0, ptr %19, align 4
  %20 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 3
  store ptr @__com_codename1_Fix_uikitGuarded___block_invoke, ptr %20, align 8
  %21 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 4
  store ptr @"__block_descriptor_40_e8_32o_e5_v8\01?0l", ptr %21, align 8
  %22 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 5
  %23 = load ptr, ptr %2, align 8
  store ptr %23, ptr %22, align 8
  call void @dispatch_async(ptr noundef @_dispatch_main_q, ptr noundef %3) #11
  br label %26

24:                                               ; preds = %13
  %25 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$setNeedsLayout"(ptr noundef %25, ptr noundef undef)
  br label %26

26:                                               ; preds = %24, %16
  ret void
}

declare ptr @"objc_msgSend$isMainThread"(ptr, ptr, ...)

; Function Attrs: nounwind willreturn memory(read)
declare ptr @dispatch_get_specific(ptr noundef) #5

; Function Attrs: nounwind
declare void @dispatch_async(ptr noundef, ptr noundef) #3

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @__com_codename1_Fix_uikitGuarded___block_invoke(ptr noundef %0) #6 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  store ptr %0, ptr %3, align 8
  %4 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %0, i32 0, i32 5
  %5 = load ptr, ptr %4, align 8
  call void @"objc_msgSend$paint"(ptr noundef %5, ptr noundef undef)
  ret void
}

; Function Attrs: noinline ssp uwtable(sync)
define linkonce_odr hidden void @__copy_helper_block_e8_32o(ptr noundef %0, ptr noundef %1) unnamed_addr #7 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr %4, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %5, i32 0, i32 5
  %8 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %6, i32 0, i32 5
  %9 = load ptr, ptr %7, align 8
  call void @_Block_object_assign(ptr %8, ptr %9, i32 3) #11
  ret void
}

declare void @_Block_object_assign(ptr noundef, ptr noundef, i32 noundef) #8

; Function Attrs: noinline ssp uwtable(sync)
define linkonce_odr hidden void @__destroy_helper_block_e8_32o(ptr noundef %0) unnamed_addr #7 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, ptr }>, ptr %3, i32 0, i32 5
  %5 = load ptr, ptr %4, align 8
  call void @_Block_object_dispose(ptr %5, i32 3) #11
  ret void
}

declare void @_Block_object_dispose(ptr noundef, i32 noundef) #8

declare ptr @"objc_msgSend$setNeedsLayout"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_uikitSafe__() #1 {
  %1 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.2", align 8
  %2 = call ptr @"objc_msgSend$redColor"(ptr noundef %1, ptr noundef undef)
  %3 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.3", align 8
  %4 = call ptr @"objc_msgSend$imageNamed:"(ptr noundef %3, ptr noundef undef, ptr noundef @_unnamed_cfstring_)
  ret void
}

declare ptr @"objc_msgSend$redColor"(ptr, ptr, ...)

declare ptr @"objc_msgSend$imageNamed:"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_missingHelper__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @cn1FixMissingHelper(ptr noundef %3)
  ret void
}

declare void @cn1FixMissingHelper(ptr noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_otherReleaseStore__() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = alloca i32, align 4
  %4 = call ptr @getThreadLocalData()
  store ptr %4, ptr %1, align 8
  %5 = load ptr, ptr %1, align 8
  %6 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %5, i32 0, i32 1
  store i32 0, ptr %2, align 4
  %7 = load i32, ptr %2, align 4
  store atomic i32 %7, ptr %6 release, align 8
  store i32 0, ptr %3, align 4
  %8 = load i32, ptr %3, align 4
  store atomic i32 %8, ptr @otherFlag release, align 4
  %9 = load ptr, ptr @sem, align 8
  %10 = call i64 @dispatch_semaphore_wait(ptr noundef %9, i64 noundef -1) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_quietLock__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @quietMutex)
  %2 = load i32, ptr @quietCount, align 4
  %3 = add nsw i32 %2, -1
  store i32 %3, ptr @quietCount, align 4
  %4 = call i32 @pthread_mutex_unlock(ptr noundef @quietMutex)
  call void @quietHolder()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @quietHolder() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @quietMutex)
  %2 = load i32, ptr @quietCount, align 4
  %3 = add nsw i32 %2, 1
  store i32 %3, ptr @quietCount, align 4
  %4 = call i32 @pthread_mutex_unlock(ptr noundef @quietMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @"\01-[FixBase block]"(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr @sem, align 8
  %6 = call i64 @dispatch_semaphore_wait(ptr noundef %5, i64 noundef -1) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @"\01-[FixSub block]"(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  %5 = alloca %struct._objc_super, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw %struct._objc_super, ptr %5, i32 0, i32 0
  store ptr %6, ptr %7, align 8
  %8 = load ptr, ptr @"OBJC_CLASSLIST_SUP_REFS_$_", align 8
  %9 = getelementptr inbounds nuw %struct._objc_super, ptr %5, i32 0, i32 1
  store ptr %8, ptr %9, align 8
  %10 = load ptr, ptr @OBJC_SELECTOR_REFERENCES_, align 8, !invariant.load !15
  call void @objc_msgSendSuper2(ptr noundef %5, ptr noundef %10)
  ret void
}

declare ptr @objc_msgSendSuper2(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_superSend__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @"objc_msgSend$block"(ptr noundef %3, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$block"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_nslHolder__() #1 {
  call void @nslHolder()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @nslHolder() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = load ptr, ptr @nsl, align 8
  call void @"objc_msgSend$lock"(ptr noundef %3, ptr noundef undef)
  %4 = call ptr @getThreadLocalData()
  store ptr %4, ptr %1, align 8
  %5 = load ptr, ptr %1, align 8
  %6 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %5, i32 0, i32 2
  store i32 0, ptr %2, align 4
  %7 = load i32, ptr %2, align 4
  store atomic i32 %7, ptr %6 release, align 4
  %8 = load ptr, ptr @sem, align 8
  %9 = call i64 @dispatch_semaphore_wait(ptr noundef %8, i64 noundef -1) #11
  br label %10

10:                                               ; preds = %15, %0
  %11 = load ptr, ptr %1, align 8
  %12 = call i32 @cn1GcTryResumeActive(ptr noundef %11)
  %13 = icmp ne i32 %12, 0
  %14 = xor i1 %13, true
  br i1 %14, label %15, label %16

15:                                               ; preds = %10
  br label %10, !llvm.loop !16

16:                                               ; preds = %10
  %17 = load ptr, ptr @nsl, align 8
  call void @"objc_msgSend$unlock"(ptr noundef %17, ptr noundef undef)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_nslContender__() #1 {
  %1 = load ptr, ptr @nsl, align 8
  call void @"objc_msgSend$lock"(ptr noundef %1, ptr noundef undef)
  %2 = load ptr, ptr @nsl, align 8
  call void @"objc_msgSend$unlock"(ptr noundef %2, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$lock"(ptr, ptr, ...)

declare ptr @"objc_msgSend$unlock"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_waitDone__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = load ptr, ptr @OBJC_SELECTOR_REFERENCES_.9, align 8, !invariant.load !15
  call void @"objc_msgSend$performSelectorOnMainThread:withObject:waitUntilDone:"(ptr noundef %3, ptr noundef undef, ptr noundef %4, ptr noundef null, i1 noundef zeroext true)
  ret void
}

declare ptr @"objc_msgSend$performSelectorOnMainThread:withObject:waitUntilDone:"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_notWaitDone__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = load ptr, ptr @OBJC_SELECTOR_REFERENCES_.9, align 8, !invariant.load !15
  call void @"objc_msgSend$performSelectorOnMainThread:withObject:waitUntilDone:"(ptr noundef %3, ptr noundef undef, ptr noundef %4, ptr noundef null, i1 noundef zeroext false)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_allocParked__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store ptr %0, ptr %2, align 8
  %5 = call ptr @getThreadLocalData()
  store ptr %5, ptr %3, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %6, i32 0, i32 2
  store i32 0, ptr %4, align 4
  %8 = load i32, ptr %4, align 4
  store atomic i32 %8, ptr %7 release, align 4
  %9 = load ptr, ptr %2, align 8
  %10 = call ptr @fixParkedWork(ptr noundef %9)
  br label %11

11:                                               ; preds = %16, %1
  %12 = load ptr, ptr %3, align 8
  %13 = call i32 @cn1GcTryResumeActive(ptr noundef %12)
  %14 = icmp ne i32 %13, 0
  %15 = xor i1 %14, true
  br i1 %15, label %16, label %17

16:                                               ; preds = %11
  br label %11, !llvm.loop !17

17:                                               ; preds = %11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal ptr @fixParkedWork(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call ptr @fixMakeResult(ptr noundef %3)
  ret ptr %4
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_fieldParked__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store ptr %0, ptr %2, align 8
  %5 = call ptr @getThreadLocalData()
  store ptr %5, ptr %3, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %6, i32 0, i32 2
  store i32 0, ptr %4, align 4
  %8 = load i32, ptr %4, align 4
  store atomic i32 %8, ptr %7 release, align 4
  %9 = load ptr, ptr %2, align 8
  %10 = getelementptr inbounds nuw %struct.obj__fix_Box, ptr %9, i32 0, i32 1
  store i32 1, ptr %10, align 8
  br label %11

11:                                               ; preds = %16, %1
  %12 = load ptr, ptr %3, align 8
  %13 = call i32 @cn1GcTryResumeActive(ptr noundef %12)
  %14 = icmp ne i32 %13, 0
  %15 = xor i1 %14, true
  br i1 %15, label %16, label %17

16:                                               ; preds = %11
  br label %11, !llvm.loop !18

17:                                               ; preds = %11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define ptr @com_codename1_Fix_convertParkCreate__(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  %5 = alloca i32, align 4
  %6 = alloca ptr, align 8
  %7 = alloca i32, align 4
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %8 = load ptr, ptr %4, align 8
  %9 = getelementptr inbounds nuw %struct.obj__fix_Box, ptr %8, i32 0, i32 1
  %10 = load i32, ptr %9, align 8
  store i32 %10, ptr %5, align 4
  %11 = call ptr @getThreadLocalData()
  store ptr %11, ptr %6, align 8
  %12 = load ptr, ptr %6, align 8
  %13 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %12, i32 0, i32 2
  store i32 0, ptr %7, align 4
  %14 = load i32, ptr %7, align 4
  store atomic i32 %14, ptr %13 release, align 4
  %15 = load ptr, ptr @sem, align 8
  %16 = call i64 @dispatch_semaphore_wait(ptr noundef %15, i64 noundef -1) #11
  br label %17

17:                                               ; preds = %22, %2
  %18 = load ptr, ptr %6, align 8
  %19 = call i32 @cn1GcTryResumeActive(ptr noundef %18)
  %20 = icmp ne i32 %19, 0
  %21 = xor i1 %20, true
  br i1 %21, label %22, label %23

22:                                               ; preds = %17
  br label %17, !llvm.loop !19

23:                                               ; preds = %17
  %24 = load ptr, ptr %3, align 8
  %25 = load i32, ptr %5, align 4
  %26 = call ptr @__NEW_ARRAY_JAVA_BYTE(ptr noundef %24, i32 noundef %25)
  ret ptr %26
}

declare ptr @__NEW_ARRAY_JAVA_BYTE(ptr noundef, i32 noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_calleeYields__() #1 {
  call void @fixMaybePark()
  %1 = load ptr, ptr @sem, align 8
  %2 = call i64 @dispatch_semaphore_wait(ptr noundef %1, i64 noundef -1) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixMaybePark() #1 {
  %1 = alloca i32, align 4
  %2 = load i32, ptr @otherFlag, align 4
  %3 = icmp ne i32 %2, 0
  br i1 %3, label %4, label %8

4:                                                ; preds = %0
  %5 = call ptr @getThreadLocalData()
  %6 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %5, i32 0, i32 2
  store i32 0, ptr %1, align 4
  %7 = load i32, ptr %1, align 4
  store atomic i32 %7, ptr %6 release, align 4
  br label %8

8:                                                ; preds = %4, %0
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_twoResumes__(i32 noundef %0) #1 {
  %2 = alloca i32, align 4
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store i32 %0, ptr %2, align 4
  %5 = call ptr @getThreadLocalData()
  store ptr %5, ptr %3, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %6, i32 0, i32 2
  store i32 0, ptr %4, align 4
  %8 = load i32, ptr %4, align 4
  store atomic i32 %8, ptr %7 release, align 4
  %9 = load ptr, ptr @sem, align 8
  %10 = call i64 @dispatch_semaphore_wait(ptr noundef %9, i64 noundef -1) #11
  %11 = load i32, ptr %2, align 4
  %12 = icmp ne i32 %11, 0
  br i1 %12, label %13, label %28

13:                                               ; preds = %1
  br label %14

14:                                               ; preds = %13
  br label %15

15:                                               ; preds = %23, %14
  %16 = load i32, ptr @otherFlag, align 4
  %17 = icmp ne i32 %16, 0
  br i1 %17, label %18, label %24

18:                                               ; preds = %15
  %19 = call i32 @cn1VirtualThreadYieldIfVirtual()
  %20 = icmp ne i32 %19, 0
  br i1 %20, label %23, label %21

21:                                               ; preds = %18
  %22 = call i32 @"\01_usleep"(i32 noundef 1000)
  br label %23

23:                                               ; preds = %21, %18
  br label %15, !llvm.loop !20

24:                                               ; preds = %15
  %25 = load ptr, ptr %3, align 8
  %26 = call i32 @cn1GcTryResumeActive(ptr noundef %25)
  br label %27

27:                                               ; preds = %24
  br label %42

28:                                               ; preds = %1
  br label %29

29:                                               ; preds = %28
  br label %30

30:                                               ; preds = %38, %29
  %31 = load i32, ptr @otherFlag, align 4
  %32 = icmp ne i32 %31, 0
  br i1 %32, label %33, label %39

33:                                               ; preds = %30
  %34 = call i32 @cn1VirtualThreadYieldIfVirtual()
  %35 = icmp ne i32 %34, 0
  br i1 %35, label %38, label %36

36:                                               ; preds = %33
  %37 = call i32 @"\01_usleep"(i32 noundef 1000)
  br label %38

38:                                               ; preds = %36, %33
  br label %30, !llvm.loop !21

39:                                               ; preds = %30
  %40 = load ptr, ptr %3, align 8
  %41 = call i32 @cn1GcTryResumeActive(ptr noundef %40)
  br label %42

42:                                               ; preds = %27, %39
  ret void
}

declare i32 @cn1VirtualThreadYieldIfVirtual() #4

declare i32 @"\01_usleep"(i32 noundef) #4

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_sdkWait__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call ptr @"objc_msgSend$startRunning"(ptr noundef %3, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$startRunning"(ptr, ptr, ...)

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define void @com_codename1_Fix_onceWait__() #2 {
  %1 = alloca ptr, align 8
  %2 = alloca ptr, align 8
  store ptr @com_codename1_Fix_onceWait__.once, ptr %1, align 8
  store ptr @__block_literal_global, ptr %2, align 8
  %3 = load ptr, ptr %1, align 8
  %4 = load i64, ptr %3, align 8
  %5 = icmp ne i64 %4, -1
  br i1 %5, label %6, label %9

6:                                                ; preds = %0
  %7 = load ptr, ptr %1, align 8
  %8 = load ptr, ptr %2, align 8
  call void @dispatch_once(ptr noundef %7, ptr noundef captures(none) %8) #11
  br label %10

9:                                                ; preds = %0
  call void asm sideeffect "", "~{memory}"() #11, !srcloc !22
  br label %10

10:                                               ; preds = %6, %9
  %11 = load ptr, ptr %1, align 8
  %12 = load i64, ptr %11, align 8
  %13 = icmp eq i64 %12, -1
  call void @llvm.assume(i1 %13)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @__com_codename1_Fix_onceWait___block_invoke(ptr noundef %0) #6 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  store ptr %0, ptr %3, align 8
  %4 = load ptr, ptr @sem, align 8
  %5 = call i64 @dispatch_semaphore_wait(ptr noundef %4, i64 noundef -1) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_enumWait__(ptr noundef %0, i64 noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca i64, align 8
  %5 = alloca <{ ptr, i32, i32, ptr, ptr, i64 }>, align 8
  store ptr %0, ptr %3, align 8
  store i64 %1, ptr %4, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 0
  store ptr @_NSConcreteStackBlock, ptr %7, align 8
  %8 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 1
  store i32 -1073741824, ptr %8, align 8
  %9 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 2
  store i32 0, ptr %9, align 4
  %10 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 3
  store ptr @__com_codename1_Fix_enumWait___block_invoke, ptr %10, align 8
  %11 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 4
  store ptr @"__block_descriptor_40_e15_v32\01?0\018Q16^B24l", ptr %11, align 8
  %12 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %5, i32 0, i32 5
  %13 = load i64, ptr %4, align 8
  store i64 %13, ptr %12, align 8
  call void @"objc_msgSend$enumerateObjectsUsingBlock:"(ptr noundef %6, ptr noundef undef, ptr noundef captures(none) %5)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @__com_codename1_Fix_enumWait___block_invoke(ptr noundef %0, ptr noundef %1, i64 noundef %2, ptr noundef %3) #6 {
  %5 = alloca ptr, align 8
  %6 = alloca ptr, align 8
  %7 = alloca i64, align 8
  %8 = alloca ptr, align 8
  %9 = alloca ptr, align 8
  store ptr %0, ptr %5, align 8
  store ptr %1, ptr %6, align 8
  store i64 %2, ptr %7, align 8
  store ptr %3, ptr %8, align 8
  store ptr %0, ptr %9, align 8
  %10 = getelementptr inbounds nuw <{ ptr, i32, i32, ptr, ptr, i64 }>, ptr %0, i32 0, i32 5
  %11 = load i64, ptr %10, align 8
  %12 = trunc i64 %11 to i32
  %13 = call i32 @"\01_usleep"(i32 noundef %12)
  ret void
}

declare ptr @"objc_msgSend$enumerateObjectsUsingBlock:"(ptr, ptr, ...)

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define void @com_codename1_Fix_asyncBlock__() #2 {
  call void @dispatch_async(ptr noundef @_dispatch_main_q, ptr noundef @__block_literal_global.11) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @__com_codename1_Fix_asyncBlock___block_invoke(ptr noundef %0) #6 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  store ptr %0, ptr %3, align 8
  %4 = load ptr, ptr @sem, align 8
  %5 = call i64 @dispatch_semaphore_wait(ptr noundef %4, i64 noundef -1) #11
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_blindCall__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void %3()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_blindTwice__(ptr noundef %0, ptr noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca ptr, align 8
  store ptr %0, ptr %3, align 8
  store ptr %1, ptr %4, align 8
  %5 = load ptr, ptr %3, align 8
  call void %5()
  %6 = load ptr, ptr %4, align 8
  call void %6()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_unlistedSelector__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call double @"objc_msgSend$systemUptime"(ptr noundef %3, ptr noundef undef)
  ret void
}

declare ptr @"objc_msgSend$systemUptime"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_switchWait__(i32 noundef %0) #1 {
  %2 = alloca i32, align 4
  store i32 %0, ptr %2, align 4
  %3 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %4 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %3, ptr noundef undef)
  br i1 %4, label %5, label %6

5:                                                ; preds = %1
  br label %14

6:                                                ; preds = %1
  %7 = load i32, ptr %2, align 4
  switch i32 %7, label %13 [
    i32 0, label %8
    i32 1, label %9
    i32 7, label %12
  ]

8:                                                ; preds = %6
  store i32 0, ptr @otherFlag, align 4
  br label %14

9:                                                ; preds = %6
  %10 = load ptr, ptr @sem, align 8
  %11 = call i64 @dispatch_semaphore_wait(ptr noundef %10, i64 noundef -1) #11
  br label %14

12:                                               ; preds = %6
  store i32 7, ptr @otherFlag, align 4
  br label %14

13:                                               ; preds = %6
  br label %14

14:                                               ; preds = %5, %13, %12, %9, %8
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_invokeWait__() #1 personality ptr @__objc_personality_v0 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = alloca ptr, align 8
  %4 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %5 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %4, ptr noundef undef)
  br i1 %5, label %6, label %7

6:                                                ; preds = %0
  br label %12

7:                                                ; preds = %0
  %8 = invoke i32 @fixQuiet()
          to label %9 unwind label %13

9:                                                ; preds = %7
  store i32 %8, ptr @otherFlag, align 4
  %10 = load ptr, ptr @sem, align 8
  %11 = call i64 @dispatch_semaphore_wait(ptr noundef %10, i64 noundef -1) #11
  br label %12

12:                                               ; preds = %6, %9, %21
  ret void

13:                                               ; preds = %7
  %14 = landingpad { ptr, i32 }
          catch ptr @OBJC_EHTYPE_id
  %15 = extractvalue { ptr, i32 } %14, 0
  store ptr %15, ptr %1, align 8
  %16 = extractvalue { ptr, i32 } %14, 1
  store i32 %16, ptr %2, align 4
  br label %17

17:                                               ; preds = %13
  %18 = load i32, ptr %2, align 4
  %19 = call i32 @llvm.eh.typeid.for.p0(ptr @OBJC_EHTYPE_id) #11
  %20 = icmp eq i32 %18, %19
  br i1 %20, label %21, label %24

21:                                               ; preds = %17
  %22 = load ptr, ptr %1, align 8
  %23 = call ptr @objc_begin_catch(ptr %22) #11
  store ptr %23, ptr %3, align 8
  call void @objc_end_catch() #11
  br label %12

24:                                               ; preds = %17
  %25 = load ptr, ptr %1, align 8
  %26 = load i32, ptr %2, align 4
  %27 = insertvalue { ptr, i32 } poison, ptr %25, 0
  %28 = insertvalue { ptr, i32 } %27, i32 %26, 1
  resume { ptr, i32 } %28
}

declare ptr @objc_begin_catch(ptr)

declare void @objc_end_catch()

declare void @objc_exception_rethrow()

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define internal i32 @fixQuiet() #2 {
  ret i32 1
}

declare i32 @__objc_personality_v0(...)

; Function Attrs: nounwind memory(none)
declare i32 @llvm.eh.typeid.for.p0(ptr) #9

; Function Attrs: noinline optnone ssp uwtable(sync)
define ptr @com_codename1_Fix_innerAlloc__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call ptr @__NEW_ARRAY_JAVA_BYTE(ptr noundef %3, i32 noundef 4)
  ret ptr %4
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_parkedCallsNative__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store ptr %0, ptr %2, align 8
  %5 = call ptr @getThreadLocalData()
  store ptr %5, ptr %3, align 8
  %6 = load ptr, ptr %3, align 8
  %7 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %6, i32 0, i32 2
  store i32 0, ptr %4, align 4
  %8 = load i32, ptr %4, align 4
  store atomic i32 %8, ptr %7 release, align 4
  %9 = load ptr, ptr %2, align 8
  call void @fixCallsNative(ptr noundef %9)
  br label %10

10:                                               ; preds = %15, %1
  %11 = load ptr, ptr %3, align 8
  %12 = call i32 @cn1GcTryResumeActive(ptr noundef %11)
  %13 = icmp ne i32 %12, 0
  %14 = xor i1 %13, true
  br i1 %14, label %15, label %16

15:                                               ; preds = %10
  br label %10, !llvm.loop !23

16:                                               ; preds = %10
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixCallsNative(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call ptr @com_codename1_Fix_innerAlloc__(ptr noundef %3)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_innerJava__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @com_codename1_Java_callback__(ptr noundef %3)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_lockCallsNative__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = call i32 @pthread_mutex_lock(ptr noundef @outerMutex)
  %4 = load ptr, ptr %2, align 8
  call void @fixLockedCallsNative(ptr noundef %4)
  %5 = call i32 @pthread_mutex_unlock(ptr noundef @outerMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixLockedCallsNative(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @com_codename1_Fix_innerJava__(ptr noundef %3)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_deepHolder__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @deepMutex)
  call void @fixDeep1()
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @deepMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep1() #1 {
  call void @fixDeep2()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_recursiveLock__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  call void @fixRecursiveLock(ptr noundef %3, i32 noundef 3)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixRecursiveLock(ptr noundef %0, i32 noundef %1) #1 {
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store ptr %0, ptr %3, align 8
  store i32 %1, ptr %4, align 4
  %5 = call i32 @pthread_mutex_lock(ptr noundef @recMutex)
  %6 = load i32, ptr %4, align 4
  %7 = icmp ne i32 %6, 0
  br i1 %7, label %8, label %12

8:                                                ; preds = %2
  %9 = load ptr, ptr %3, align 8
  %10 = load i32, ptr %4, align 4
  %11 = sub nsw i32 %10, 1
  call void @fixRecursiveLock(ptr noundef %9, i32 noundef %11)
  br label %14

12:                                               ; preds = %2
  %13 = load ptr, ptr %3, align 8
  call void @com_codename1_Java_callback__(ptr noundef %13)
  br label %14

14:                                               ; preds = %12, %8
  %15 = call i32 @pthread_mutex_unlock(ptr noundef @recMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_recursiveHolderWaits__() #1 {
  call void @fixRecursiveHolderWaits(i32 noundef 2)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixRecursiveHolderWaits(i32 noundef %0) #1 {
  %2 = alloca i32, align 4
  %3 = alloca ptr, align 8
  %4 = alloca i32, align 4
  store i32 %0, ptr %2, align 4
  %5 = load i32, ptr %2, align 4
  %6 = icmp eq i32 %5, 0
  br i1 %6, label %7, label %21

7:                                                ; preds = %1
  %8 = call ptr @getThreadLocalData()
  store ptr %8, ptr %3, align 8
  %9 = load ptr, ptr %3, align 8
  %10 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %9, i32 0, i32 2
  store i32 0, ptr %4, align 4
  %11 = load i32, ptr %4, align 4
  store atomic i32 %11, ptr %10 release, align 4
  %12 = load ptr, ptr @sem, align 8
  %13 = call i64 @dispatch_semaphore_wait(ptr noundef %12, i64 noundef -1) #11
  br label %14

14:                                               ; preds = %19, %7
  %15 = load ptr, ptr %3, align 8
  %16 = call i32 @cn1GcTryResumeActive(ptr noundef %15)
  %17 = icmp ne i32 %16, 0
  %18 = xor i1 %17, true
  br i1 %18, label %19, label %20

19:                                               ; preds = %14
  br label %14, !llvm.loop !24

20:                                               ; preds = %14
  br label %26

21:                                               ; preds = %1
  %22 = call i32 @pthread_mutex_lock(ptr noundef @recWaitMutex)
  %23 = load i32, ptr %2, align 4
  %24 = sub nsw i32 %23, 1
  call void @fixRecursiveHolderWaits(i32 noundef %24)
  %25 = call i32 @pthread_mutex_unlock(ptr noundef @recWaitMutex)
  br label %26

26:                                               ; preds = %21, %20
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_fileExists__(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  %3 = alloca i8, align 1
  store ptr %0, ptr %2, align 8
  %4 = load ptr, ptr %2, align 8
  %5 = call zeroext i1 @"objc_msgSend$fileExistsAtPath:"(ptr noundef %4, ptr noundef undef, ptr noundef @_unnamed_cfstring_.13)
  %6 = load ptr, ptr %2, align 8
  %7 = call zeroext i1 @"objc_msgSend$fileExistsAtPath:isDirectory:"(ptr noundef %6, ptr noundef undef, ptr noundef @_unnamed_cfstring_.13, ptr noundef %3)
  ret void
}

declare ptr @"objc_msgSend$fileExistsAtPath:"(ptr, ptr, ...)

declare ptr @"objc_msgSend$fileExistsAtPath:isDirectory:"(ptr, ptr, ...)

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_mainOnlyHolder__() #1 {
  call void @mainOnlyHolder()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @mainOnlyHolder() #1 {
  %1 = load ptr, ptr @"OBJC_CLASSLIST_REFERENCES_$_.1", align 8
  %2 = call zeroext i1 @"objc_msgSend$isMainThread"(ptr noundef %1, ptr noundef undef)
  br i1 %2, label %3, label %8

3:                                                ; preds = %0
  %4 = call i32 @pthread_mutex_lock(ptr noundef @mainHeldMutex)
  %5 = load ptr, ptr @sem, align 8
  %6 = call i64 @dispatch_semaphore_wait(ptr noundef %5, i64 noundef -1) #11
  %7 = call i32 @pthread_mutex_unlock(ptr noundef @mainHeldMutex)
  br label %8

8:                                                ; preds = %3, %0
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_mainHeldContender__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @mainHeldMutex)
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @mainHeldMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_resumeUnderLock__() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call ptr @getThreadLocalData()
  store ptr %3, ptr %1, align 8
  %4 = load ptr, ptr %1, align 8
  %5 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %4, i32 0, i32 2
  store i32 0, ptr %2, align 4
  %6 = load i32, ptr %2, align 4
  store atomic i32 %6, ptr %5 release, align 4
  %7 = call i32 @pthread_mutex_lock(ptr noundef @resumeHeldMutex)
  br label %8

8:                                                ; preds = %13, %0
  %9 = load ptr, ptr %1, align 8
  %10 = call i32 @cn1GcTryResumeActive(ptr noundef %9)
  %11 = icmp ne i32 %10, 0
  %12 = xor i1 %11, true
  br i1 %12, label %13, label %14

13:                                               ; preds = %8
  br label %8, !llvm.loop !25

14:                                               ; preds = %8
  %15 = call i32 @pthread_mutex_unlock(ptr noundef @resumeHeldMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_resumeHeldContender__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @resumeHeldMutex)
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @resumeHeldMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_resumeAfterUnlock__() #1 {
  %1 = alloca ptr, align 8
  %2 = alloca i32, align 4
  %3 = call ptr @getThreadLocalData()
  store ptr %3, ptr %1, align 8
  %4 = load ptr, ptr %1, align 8
  %5 = getelementptr inbounds nuw %struct.ThreadLocalData, ptr %4, i32 0, i32 2
  store i32 0, ptr %2, align 4
  %6 = load i32, ptr %2, align 4
  store atomic i32 %6, ptr %5 release, align 4
  %7 = call i32 @pthread_mutex_lock(ptr noundef @resumeAfterMutex)
  %8 = call i32 @pthread_mutex_unlock(ptr noundef @resumeAfterMutex)
  br label %9

9:                                                ; preds = %14, %0
  %10 = load ptr, ptr %1, align 8
  %11 = call i32 @cn1GcTryResumeActive(ptr noundef %10)
  %12 = icmp ne i32 %11, 0
  %13 = xor i1 %12, true
  br i1 %13, label %14, label %15

14:                                               ; preds = %9
  br label %9, !llvm.loop !26

15:                                               ; preds = %9
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define void @com_codename1_Fix_resumeAfterContender__() #1 {
  %1 = call i32 @pthread_mutex_lock(ptr noundef @resumeAfterMutex)
  %2 = call i32 @pthread_mutex_unlock(ptr noundef @resumeAfterMutex)
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal ptr @fixMakeResult(ptr noundef %0) #1 {
  %2 = alloca ptr, align 8
  store ptr %0, ptr %2, align 8
  %3 = load ptr, ptr %2, align 8
  %4 = call ptr @__NEW_ARRAY_JAVA_BYTE(ptr noundef %3, i32 noundef 4)
  ret ptr %4
}

; Function Attrs: nounwind
declare void @dispatch_once(ptr noundef, ptr noundef captures(none)) #3

; Function Attrs: nocallback nofree nosync nounwind willreturn memory(inaccessiblemem: write)
declare void @llvm.assume(i1 noundef) #10

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep2() #1 {
  call void @fixDeep3()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep3() #1 {
  call void @fixDeep4()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep4() #1 {
  call void @fixDeep5()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep5() #1 {
  call void @fixDeep6()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep6() #1 {
  call void @fixDeep7()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep7() #1 {
  call void @fixDeep8()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep8() #1 {
  call void @fixDeep9()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep9() #1 {
  call void @fixDeep10()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep10() #1 {
  call void @fixDeep11()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep11() #1 {
  call void @fixDeep12()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep12() #1 {
  call void @fixDeep13()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep13() #1 {
  call void @fixDeep14()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep14() #1 {
  call void @fixDeep15()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep15() #1 {
  call void @fixDeep16()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep16() #1 {
  call void @fixDeep17()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep17() #1 {
  call void @fixDeep18()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep18() #1 {
  call void @fixDeep19()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep19() #1 {
  call void @fixDeep20()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep20() #1 {
  call void @fixDeep21()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep21() #1 {
  call void @fixDeep22()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep22() #1 {
  call void @fixDeep23()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep23() #1 {
  call void @fixDeep24()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep24() #1 {
  call void @fixDeep25()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep25() #1 {
  call void @fixDeep26()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep26() #1 {
  call void @fixDeep27()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep27() #1 {
  call void @fixDeep28()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep28() #1 {
  call void @fixDeep29()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep29() #1 {
  call void @fixDeep30()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep30() #1 {
  call void @fixDeep31()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep31() #1 {
  call void @fixDeep32()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep32() #1 {
  call void @fixDeep33()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep33() #1 {
  call void @fixDeep34()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep34() #1 {
  call void @fixDeep35()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep35() #1 {
  call void @fixDeep36()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep36() #1 {
  call void @fixDeep37()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep37() #1 {
  call void @fixDeep38()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep38() #1 {
  call void @fixDeep39()
  ret void
}

; Function Attrs: noinline optnone ssp uwtable(sync)
define internal void @fixDeep39() #1 {
  call void @fixDeep40()
  ret void
}

; Function Attrs: noinline nounwind optnone ssp uwtable(sync)
define internal void @fixDeep40() #2 {
  %1 = load ptr, ptr @sem, align 8
  %2 = call i64 @dispatch_semaphore_wait(ptr noundef %1, i64 noundef -1) #11
  ret void
}

attributes #0 = { "objc_arc_inert" }
attributes #1 = { noinline optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #2 = { noinline nounwind optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #3 = { nounwind "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #4 = { "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #5 = { nounwind willreturn memory(read) "frame-pointer"="non-leaf" "no-trapping-math"="true" "probe-stack"="__chkstk_darwin" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #6 = { noinline optnone ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #7 = { noinline ssp uwtable(sync) "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #8 = { "frame-pointer"="non-leaf" "no-trapping-math"="true" "stack-protector-buffer-size"="8" "target-cpu"="apple-a7" "target-features"="+aes,+fp-armv8,+neon,+perfmon,+sha2,+v8a" }
attributes #9 = { nounwind memory(none) }
attributes #10 = { nocallback nofree nosync nounwind willreturn memory(inaccessiblemem: write) }
attributes #11 = { nounwind }
attributes #12 = { nounwind willreturn memory(read) }

!llvm.module.flags = !{!0, !1, !2, !3, !4, !5, !6, !7, !8, !9, !10}
!llvm.ident = !{!11}

!0 = !{i32 2, !"SDK Version", [2 x i32] [i32 27, i32 0]}
!1 = !{i32 1, !"Objective-C Version", i32 2}
!2 = !{i32 1, !"Objective-C Image Info Version", i32 0}
!3 = !{i32 1, !"Objective-C Image Info Section", !"__DATA,__objc_imageinfo,regular,no_dead_strip"}
!4 = !{i32 1, !"Objective-C Garbage Collection", i8 0}
!5 = !{i32 1, !"Objective-C Class Properties", i32 64}
!6 = !{i32 1, !"Objective-C Enforce ClassRO Pointer Signing", i8 0}
!7 = !{i32 1, !"wchar_size", i32 4}
!8 = !{i32 8, !"PIC Level", i32 2}
!9 = !{i32 7, !"uwtable", i32 1}
!10 = !{i32 7, !"frame-pointer", i32 1}
!11 = !{!"Apple clang version 21.0.0 (clang-2100.3.34.2)"}
!12 = distinct !{!12, !13}
!13 = !{!"llvm.loop.mustprogress"}
!14 = distinct !{!14, !13}
!15 = !{}
!16 = distinct !{!16, !13}
!17 = distinct !{!17, !13}
!18 = distinct !{!18, !13}
!19 = distinct !{!19, !13}
!20 = distinct !{!20, !13}
!21 = distinct !{!21, !13}
!22 = !{i64 2151986472}
!23 = distinct !{!23, !13}
!24 = distinct !{!24, !13}
!25 = distinct !{!25, !13}
!26 = distinct !{!26, !13}
