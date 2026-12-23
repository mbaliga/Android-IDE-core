#import <Foundation/NSArray.h>
#import <Foundation/NSDictionary.h>
#import <Foundation/NSError.h>
#import <Foundation/NSObject.h>
#import <Foundation/NSSet.h>
#import <Foundation/NSString.h>
#import <Foundation/NSValue.h>

@class FonebrewCoreAgentState, FonebrewCoreBlocks, FonebrewCoreChatRoom, FonebrewCoreChatState, FonebrewCoreChatsRoom, FonebrewCoreChatsState, FonebrewCoreChecksState, FonebrewCoreCiState, FonebrewCoreDevelopRoom, FonebrewCoreDevelopState, FonebrewCoreDictation, FonebrewCoreDocumentsRoom, FonebrewCoreDocumentsState, FonebrewCoreEditState, FonebrewCoreFeed<S>, FonebrewCoreFonebrew, FonebrewCoreFonebrewCompanion, FonebrewCoreFonebrewSaid, FonebrewCoreHearing, FonebrewCoreIncognitoRoom, FonebrewCoreIncognitoState, FonebrewCoreKotlinArray<T>, FonebrewCoreKotlinEnum<E>, FonebrewCoreKotlinEnumCompanion, FonebrewCoreLlamaAsk, FonebrewCoreLoopsRoom, FonebrewCoreLoopsState, FonebrewCoreModelsRoom, FonebrewCoreModelsState, FonebrewCoreRunsRoom, FonebrewCoreRunsState, FonebrewCoreSearchRoom, FonebrewCoreSearchState, FonebrewCoreSettingsRoom, FonebrewCoreSettingsState, FonebrewCoreTalkRoom, FonebrewCoreTalkState, FonebrewCoreThisPhone, FonebrewCoreTodoRoom, FonebrewCoreTodoState, FonebrewCoreTreeRoom, FonebrewCoreTreeState, FonebrewCoreUiAnswer, FonebrewCoreUiBlock, FonebrewCoreUiBlockKind, FonebrewCoreUiChange, FonebrewCoreUiChat, FonebrewCoreUiChatGroup, FonebrewCoreUiCheck, FonebrewCoreUiCiRun, FonebrewCoreUiClash, FonebrewCoreUiCloudQuestion, FonebrewCoreUiDiffLine, FonebrewCoreUiDownload, FonebrewCoreUiFamily, FonebrewCoreUiFile, FonebrewCoreUiFileDiff, FonebrewCoreUiFree, FonebrewCoreUiHit, FonebrewCoreUiHost, FonebrewCoreUiImport, FonebrewCoreUiLocal, FonebrewCoreUiLoop, FonebrewCoreUiMe, FonebrewCoreUiMention, FonebrewCoreUiModel, FonebrewCoreUiOpenFile, FonebrewCoreUiPainted, FonebrewCoreUiPicture, FonebrewCoreUiPlace, FonebrewCoreUiPrivateTurn, FonebrewCoreUiProposal, FonebrewCoreUiProvider, FonebrewCoreUiRecord, FonebrewCoreUiRecordLine, FonebrewCoreUiRow, FonebrewCoreUiRun, FonebrewCoreUiRunQuestion, FonebrewCoreUiRunSheet, FonebrewCoreUiRunStep, FonebrewCoreUiSeat, FonebrewCoreUiShelfModel, FonebrewCoreUiSize, FonebrewCoreUiSource, FonebrewCoreUiStep, FonebrewCoreUiTask, FonebrewCoreUiTidy, FonebrewCoreUiTiming, FonebrewCoreUiTreeRow, FonebrewCoreUiTrial, FonebrewCoreUiTurn, FonebrewCoreUiUse, FonebrewCoreUiVoice, FonebrewCoreUiVoiceAnswer, FonebrewCoreUiWay, FonebrewCoreUiWayOut, FonebrewCoreVoicesRoom, FonebrewCoreVoicesState, FonebrewCoreWatch, NSData;

@protocol FonebrewCoreKotlinComparable, FonebrewCoreKotlinIterator, FonebrewCoreLlamaHost, FonebrewCoreLlamaPieces, FonebrewCoreSignHost, FonebrewCoreVoiceEars, FonebrewCoreVoiceMouth;

NS_ASSUME_NONNULL_BEGIN
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wunknown-warning-option"
#pragma clang diagnostic ignored "-Wincompatible-property-type"
#pragma clang diagnostic ignored "-Wnullability"

#pragma push_macro("_Nullable_result")
#if !__has_feature(nullability_nullable_result)
#undef _Nullable_result
#define _Nullable_result _Nullable
#endif

__attribute__((swift_name("KotlinBase")))
@interface FonebrewCoreBase : NSObject
- (instancetype)init __attribute__((unavailable));
+ (instancetype)new __attribute__((unavailable));
+ (void)initialize __attribute__((objc_requires_super));
@end

@interface FonebrewCoreBase (FonebrewCoreBaseCopying) <NSCopying>
@end

__attribute__((swift_name("KotlinMutableSet")))
@interface FonebrewCoreMutableSet<ObjectType> : NSMutableSet<ObjectType>
@end

__attribute__((swift_name("KotlinMutableDictionary")))
@interface FonebrewCoreMutableDictionary<KeyType, ObjectType> : NSMutableDictionary<KeyType, ObjectType>
@end

@interface NSError (NSErrorFonebrewCoreKotlinException)
@property (readonly) id _Nullable kotlinException;
@end

__attribute__((swift_name("KotlinNumber")))
@interface FonebrewCoreNumber : NSNumber
- (instancetype)initWithChar:(char)value __attribute__((unavailable));
- (instancetype)initWithUnsignedChar:(unsigned char)value __attribute__((unavailable));
- (instancetype)initWithShort:(short)value __attribute__((unavailable));
- (instancetype)initWithUnsignedShort:(unsigned short)value __attribute__((unavailable));
- (instancetype)initWithInt:(int)value __attribute__((unavailable));
- (instancetype)initWithUnsignedInt:(unsigned int)value __attribute__((unavailable));
- (instancetype)initWithLong:(long)value __attribute__((unavailable));
- (instancetype)initWithUnsignedLong:(unsigned long)value __attribute__((unavailable));
- (instancetype)initWithLongLong:(long long)value __attribute__((unavailable));
- (instancetype)initWithUnsignedLongLong:(unsigned long long)value __attribute__((unavailable));
- (instancetype)initWithFloat:(float)value __attribute__((unavailable));
- (instancetype)initWithDouble:(double)value __attribute__((unavailable));
- (instancetype)initWithBool:(BOOL)value __attribute__((unavailable));
- (instancetype)initWithInteger:(NSInteger)value __attribute__((unavailable));
- (instancetype)initWithUnsignedInteger:(NSUInteger)value __attribute__((unavailable));
+ (instancetype)numberWithChar:(char)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedChar:(unsigned char)value __attribute__((unavailable));
+ (instancetype)numberWithShort:(short)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedShort:(unsigned short)value __attribute__((unavailable));
+ (instancetype)numberWithInt:(int)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedInt:(unsigned int)value __attribute__((unavailable));
+ (instancetype)numberWithLong:(long)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedLong:(unsigned long)value __attribute__((unavailable));
+ (instancetype)numberWithLongLong:(long long)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedLongLong:(unsigned long long)value __attribute__((unavailable));
+ (instancetype)numberWithFloat:(float)value __attribute__((unavailable));
+ (instancetype)numberWithDouble:(double)value __attribute__((unavailable));
+ (instancetype)numberWithBool:(BOOL)value __attribute__((unavailable));
+ (instancetype)numberWithInteger:(NSInteger)value __attribute__((unavailable));
+ (instancetype)numberWithUnsignedInteger:(NSUInteger)value __attribute__((unavailable));
@end

__attribute__((swift_name("KotlinByte")))
@interface FonebrewCoreByte : FonebrewCoreNumber
- (instancetype)initWithChar:(char)value;
+ (instancetype)numberWithChar:(char)value;
@end

__attribute__((swift_name("KotlinUByte")))
@interface FonebrewCoreUByte : FonebrewCoreNumber
- (instancetype)initWithUnsignedChar:(unsigned char)value;
+ (instancetype)numberWithUnsignedChar:(unsigned char)value;
@end

__attribute__((swift_name("KotlinShort")))
@interface FonebrewCoreShort : FonebrewCoreNumber
- (instancetype)initWithShort:(short)value;
+ (instancetype)numberWithShort:(short)value;
@end

__attribute__((swift_name("KotlinUShort")))
@interface FonebrewCoreUShort : FonebrewCoreNumber
- (instancetype)initWithUnsignedShort:(unsigned short)value;
+ (instancetype)numberWithUnsignedShort:(unsigned short)value;
@end

__attribute__((swift_name("KotlinInt")))
@interface FonebrewCoreInt : FonebrewCoreNumber
- (instancetype)initWithInt:(int)value;
+ (instancetype)numberWithInt:(int)value;
@end

__attribute__((swift_name("KotlinUInt")))
@interface FonebrewCoreUInt : FonebrewCoreNumber
- (instancetype)initWithUnsignedInt:(unsigned int)value;
+ (instancetype)numberWithUnsignedInt:(unsigned int)value;
@end

__attribute__((swift_name("KotlinLong")))
@interface FonebrewCoreLong : FonebrewCoreNumber
- (instancetype)initWithLongLong:(long long)value;
+ (instancetype)numberWithLongLong:(long long)value;
@end

__attribute__((swift_name("KotlinULong")))
@interface FonebrewCoreULong : FonebrewCoreNumber
- (instancetype)initWithUnsignedLongLong:(unsigned long long)value;
+ (instancetype)numberWithUnsignedLongLong:(unsigned long long)value;
@end

__attribute__((swift_name("KotlinFloat")))
@interface FonebrewCoreFloat : FonebrewCoreNumber
- (instancetype)initWithFloat:(float)value;
+ (instancetype)numberWithFloat:(float)value;
@end

__attribute__((swift_name("KotlinDouble")))
@interface FonebrewCoreDouble : FonebrewCoreNumber
- (instancetype)initWithDouble:(double)value;
+ (instancetype)numberWithDouble:(double)value;
@end

__attribute__((swift_name("KotlinBoolean")))
@interface FonebrewCoreBoolean : FonebrewCoreNumber
- (instancetype)initWithBool:(BOOL)value;
+ (instancetype)numberWithBool:(BOOL)value;
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("AgentState")))
@interface FonebrewCoreAgentState : FonebrewCoreBase
- (instancetype)initWithMine:(BOOL)mine busy:(BOOL)busy goal:(NSString *)goal status:(NSString * _Nullable)status steps:(NSArray<FonebrewCoreUiRunStep *> *)steps question:(FonebrewCoreUiRunQuestion * _Nullable)question done:(BOOL)done words:(NSString * _Nullable)words facts:(NSArray<NSString *> *)facts diffs:(NSArray<FonebrewCoreUiFileDiff *> *)diffs models:(NSArray<FonebrewCoreUiModel *> *)models canChoose:(BOOL)canChoose works:(BOOL)works withoutAsking:(BOOL)withoutAsking ownBranch:(BOOL)ownBranch judge:(BOOL)judge limit:(NSString *)limit noLimit:(BOOL)noLimit elsewhere:(NSString * _Nullable)elsewhere __attribute__((swift_name("init(mine:busy:goal:status:steps:question:done:words:facts:diffs:models:canChoose:works:withoutAsking:ownBranch:judge:limit:noLimit:elsewhere:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) BOOL canChoose __attribute__((swift_name("canChoose")));
@property (readonly) NSArray<FonebrewCoreUiFileDiff *> *diffs __attribute__((swift_name("diffs")));
@property (readonly) BOOL done __attribute__((swift_name("done")));
@property (readonly) NSString * _Nullable elsewhere __attribute__((swift_name("elsewhere")));
@property (readonly) NSArray<NSString *> *facts __attribute__((swift_name("facts")));
@property (readonly) NSString *goal __attribute__((swift_name("goal")));
@property (readonly) BOOL judge __attribute__((swift_name("judge")));
@property (readonly) NSString *limit __attribute__((swift_name("limit")));
@property (readonly) BOOL mine __attribute__((swift_name("mine")));
@property (readonly) NSArray<FonebrewCoreUiModel *> *models __attribute__((swift_name("models")));
@property (readonly) BOOL noLimit __attribute__((swift_name("noLimit")));
@property (readonly) BOOL ownBranch __attribute__((swift_name("ownBranch")));
@property (readonly) FonebrewCoreUiRunQuestion * _Nullable question __attribute__((swift_name("question")));
@property (readonly) NSString * _Nullable status __attribute__((swift_name("status")));
@property (readonly) NSArray<FonebrewCoreUiRunStep *> *steps __attribute__((swift_name("steps")));
@property (readonly) BOOL withoutAsking __attribute__((swift_name("withoutAsking")));
@property (readonly) NSString * _Nullable words __attribute__((swift_name("words")));
@property (readonly) BOOL works __attribute__((swift_name("works")));
@end


/** Splits Markdown into blocks. A reply still being written may end in the middle of anything, so an open fence is code to its end. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Blocks")))
@interface FonebrewCoreBlocks : FonebrewCoreBase
+ (instancetype)alloc __attribute__((unavailable));

/** Splits Markdown into blocks. A reply still being written may end in the middle of anything, so an open fence is code to its end. */
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
+ (instancetype)blocks __attribute__((swift_name("init()")));
@property (class, readonly, getter=shared) FonebrewCoreBlocks *shared __attribute__((swift_name("shared")));
- (NSArray<FonebrewCoreUiDiffLine *> *)diffText:(NSString *)text __attribute__((swift_name("diff(text:)")));
- (NSArray<FonebrewCoreUiBlock *> *)ofMarkdown:(NSString *)markdown __attribute__((swift_name("of(markdown:)")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ChatRoom")))
@interface FonebrewCoreChatRoom : FonebrewCoreBase
- (void)acceptCloud __attribute__((swift_name("acceptCloud()")));
- (void)addDocumentId:(NSString *)id __attribute__((swift_name("addDocument(id:)")));
- (void)answerNow __attribute__((swift_name("answerNow()")));
- (void)askAboutDocumentId:(NSString *)documentId __attribute__((swift_name("askAbout(documentId:)")));
- (void)attachPicturePath:(NSString *)path __attribute__((swift_name("attachPicture(path:)")));
- (void)attachVideoPath:(NSString *)path __attribute__((swift_name("attachVideo(path:)")));
- (void)branchFromId:(NSString *)id __attribute__((swift_name("branchFrom(id:)")));
- (void)clearError __attribute__((swift_name("clearError()")));
- (void)compact __attribute__((swift_name("compact()")));
- (void)continueWithAnswerId:(NSString *)answerId __attribute__((swift_name("continueWith(answerId:)")));
- (NSString *)draft __attribute__((swift_name("draft()")));
- (void)dropDocumentId:(NSString *)id __attribute__((swift_name("dropDocument(id:)")));
- (void)dropPictureId:(NSString *)id __attribute__((swift_name("dropPicture(id:)")));
- (void)dropQuestion __attribute__((swift_name("dropQuestion()")));
- (void)dropRewrite __attribute__((swift_name("dropRewrite()")));
- (void)forkFromId:(NSString *)id __attribute__((swift_name("forkFrom(id:)")));
- (void)keepDraftChat:(NSString *)chat text:(NSString *)text __attribute__((swift_name("keepDraft(chat:text:)")));
- (void)likeId:(NSString *)id grade:(int32_t)grade __attribute__((swift_name("like(id:grade:)")));
- (NSString *)limitMoney __attribute__((swift_name("limitMoney()")));
- (NSString *)limitTokens __attribute__((swift_name("limitTokens()")));
- (void)makeTaskId:(NSString *)id __attribute__((swift_name("makeTask(id:)")));
- (void)markChapterId:(NSString *)id name:(NSString *)name __attribute__((swift_name("markChapter(id:name:)")));
- (void)mergeAnswers __attribute__((swift_name("mergeAnswers()")));
- (void)nameVersionId:(NSString *)id name:(NSString *)name __attribute__((swift_name("nameVersion(id:name:)")));
- (void)openRootId:(NSString *)rootId __attribute__((swift_name("open(rootId:)")));
- (void)openAtRootId:(NSString *)rootId messageId:(NSString *)messageId __attribute__((swift_name("openAt(rootId:messageId:)")));

/** The part of a document an answer leans on. */
- (void)openPlacePlace:(FonebrewCoreUiPlace *)place then:(void (^)(NSString *))then __attribute__((swift_name("openPlace(place:then:)")));

/** The other way the chat went at the message before [id]. */
- (void)otherWayId:(NSString *)id forward:(BOOL)forward __attribute__((swift_name("otherWay(id:forward:)")));
- (NSString * _Nullable)placesLineTurn:(FonebrewCoreUiTurn *)turn __attribute__((swift_name("placesLine(turn:)")));
- (NSString *)plainId:(NSString *)id __attribute__((swift_name("plain(id:)")));
- (void)retry __attribute__((swift_name("retry()")));
- (void)rewindToId:(NSString *)id __attribute__((swift_name("rewindTo(id:)")));
- (void)rewriteDraftText:(NSString *)text __attribute__((swift_name("rewriteDraft(text:)")));

/** A line at the bottom of the screen, for what the screen itself found out. */
- (void)sayLine:(NSString *)line __attribute__((swift_name("say(line:)")));
- (void)sendText:(NSString *)text __attribute__((swift_name("send(text:)")));

/** False when [money] can't be read as an amount. */
- (BOOL)setLimitMoney:(NSString *)money tokens:(NSString *)tokens everyChat:(BOOL)everyChat __attribute__((swift_name("setLimit(money:tokens:everyChat:)")));

/** "one", "voices", "models" or "picture". */
- (void)setModeMode:(NSString *)mode __attribute__((swift_name("setMode(mode:)")));
- (void)setWebSearchOn:(BOOL)on __attribute__((swift_name("setWebSearch(on:)")));
- (NSArray<FonebrewCoreUiSource *> *)sourcesId:(NSString *)id __attribute__((swift_name("sources(id:)")));

/** The words of a message as they should be said: no marks, no code read out letter by letter. */
- (NSString *)spokenId:(NSString *)id __attribute__((swift_name("spoken(id:)")));
- (void)starId:(NSString *)id __attribute__((swift_name("star(id:)")));
- (void)startFromId:(NSString *)id __attribute__((swift_name("startFrom(id:)")));
- (void)startNewChat __attribute__((swift_name("startNewChat()")));
- (void)stayHere __attribute__((swift_name("stayHere()")));
- (void)stop __attribute__((swift_name("stop()")));
- (void)tookBack __attribute__((swift_name("tookBack()")));
- (void)tryAgainId:(NSString *)id __attribute__((swift_name("tryAgain(id:)")));
- (NSString *)usedLine __attribute__((swift_name("usedLine()")));
@property (readonly) NSString *draftKey __attribute__((swift_name("draftKey")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreChatState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ChatState")))
@interface FonebrewCoreChatState : FonebrewCoreBase
- (instancetype)initWithChatId:(NSString * _Nullable)chatId title:(NSString *)title turns:(NSArray<FonebrewCoreUiTurn *> *)turns answers:(NSArray<FonebrewCoreUiVoiceAnswer *> *)answers model:(NSString *)model cloud:(BOOL)cloud place:(NSString *)place needsModel:(BOOL)needsModel canSend:(BOOL)canSend busy:(BOOL)busy status:(NSString * _Nullable)status error:(NSString * _Nullable)error attached:(NSArray<FonebrewCoreUiRow *> *)attached documents:(NSArray<FonebrewCoreUiRow *> *)documents video:(NSString * _Nullable)video mode:(NSString *)mode webSearch:(BOOL)webSearch canSearchWeb:(BOOL)canSearchWeb canRetry:(BOOL)canRetry question:(FonebrewCoreUiCloudQuestion * _Nullable)question givenBack:(NSString * _Nullable)givenBack suggestion:(NSString * _Nullable)suggestion unanswered:(BOOL)unanswered limitLine:(NSString * _Nullable)limitLine limitReached:(BOOL)limitReached mentions:(NSArray<FonebrewCoreUiMention *> *)mentions chapters:(NSArray<FonebrewCoreUiRow *> *)chapters __attribute__((swift_name("init(chatId:title:turns:answers:model:cloud:place:needsModel:canSend:busy:status:error:attached:documents:video:mode:webSearch:canSearchWeb:canRetry:question:givenBack:suggestion:unanswered:limitLine:limitReached:mentions:chapters:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiVoiceAnswer *> *answers __attribute__((swift_name("answers")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *attached __attribute__((swift_name("attached")));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) BOOL canRetry __attribute__((swift_name("canRetry")));
@property (readonly) BOOL canSearchWeb __attribute__((swift_name("canSearchWeb")));
@property (readonly) BOOL canSend __attribute__((swift_name("canSend")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *chapters __attribute__((swift_name("chapters")));
@property (readonly) NSString * _Nullable chatId __attribute__((swift_name("chatId")));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *documents __attribute__((swift_name("documents")));
@property (readonly) NSString * _Nullable error __attribute__((swift_name("error")));
@property (readonly) NSString * _Nullable givenBack __attribute__((swift_name("givenBack")));
@property (readonly) NSString * _Nullable limitLine __attribute__((swift_name("limitLine")));
@property (readonly) BOOL limitReached __attribute__((swift_name("limitReached")));
@property (readonly) NSArray<FonebrewCoreUiMention *> *mentions __attribute__((swift_name("mentions")));
@property (readonly) NSString *mode __attribute__((swift_name("mode")));
@property (readonly) NSString *model __attribute__((swift_name("model")));

/** No model yet: the chat shows the sizes and a first message waits in the box. */
@property (readonly) BOOL needsModel __attribute__((swift_name("needsModel")));
@property (readonly) NSString *place __attribute__((swift_name("place")));
@property (readonly) FonebrewCoreUiCloudQuestion * _Nullable question __attribute__((swift_name("question")));
@property (readonly) NSString * _Nullable status __attribute__((swift_name("status")));
@property (readonly) NSString * _Nullable suggestion __attribute__((swift_name("suggestion")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@property (readonly) NSArray<FonebrewCoreUiTurn *> *turns __attribute__((swift_name("turns")));
@property (readonly) BOOL unanswered __attribute__((swift_name("unanswered")));
@property (readonly) NSString * _Nullable video __attribute__((swift_name("video")));
@property (readonly) BOOL webSearch __attribute__((swift_name("webSearch")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ChatsRoom")))
@interface FonebrewCoreChatsRoom : FonebrewCoreBase
- (void)archiveId:(NSString *)id __attribute__((swift_name("archive(id:)")));

/** Turns a chat into a document that loops can be made from; [then] gets its id. */
- (void)asDocumentId:(NSString *)id then:(void (^)(NSString *))then __attribute__((swift_name("asDocument(id:then:)")));
- (void)dropSuggestionId:(NSString *)id __attribute__((swift_name("dropSuggestion(id:)")));
- (void)onlyTagTag:(NSString * _Nullable)tag __attribute__((swift_name("onlyTag(tag:)")));
- (void)putInProjectId:(NSString *)id project:(NSString *)project __attribute__((swift_name("putInProject(id:project:)")));

/** Writes down what ran in a chat, and where; [then] gets the record's id. */
- (void)recordId:(NSString *)id then:(void (^)(NSString *))then __attribute__((swift_name("record(id:then:)")));
- (void)renameId:(NSString *)id name:(NSString *)name __attribute__((swift_name("rename(id:name:)")));
- (void)showTab:(NSString *)tab __attribute__((swift_name("show(tab:)")));
- (void)sortById:(NSString *)id __attribute__((swift_name("sortBy(id:)")));
- (void)starId:(NSString *)id __attribute__((swift_name("star(id:)")));
- (void)takeAll __attribute__((swift_name("takeAll()")));
- (void)takeSuggestionId:(NSString *)id __attribute__((swift_name("takeSuggestion(id:)")));
- (void)tidyUp __attribute__((swift_name("tidyUp()")));
- (void)undoTidying __attribute__((swift_name("undoTidying()")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *sorts __attribute__((swift_name("sorts")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreChatsState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ChatsState")))
@interface FonebrewCoreChatsState : FonebrewCoreBase
- (instancetype)initWithTab:(NSString *)tab sort:(NSString *)sort groups:(NSArray<FonebrewCoreUiChatGroup *> *)groups pictures:(NSArray<FonebrewCoreUiPicture *> *)pictures empty:(NSString * _Nullable)empty hasArchived:(BOOL)hasArchived tags:(NSArray<NSString *> *)tags tag:(NSString * _Nullable)tag projects:(NSArray<NSString *> *)projects tidy:(NSArray<FonebrewCoreUiTidy *> *)tidy busy:(BOOL)busy __attribute__((swift_name("init(tab:sort:groups:pictures:empty:hasArchived:tags:tag:projects:tidy:busy:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) NSString * _Nullable empty __attribute__((swift_name("empty")));
@property (readonly) NSArray<FonebrewCoreUiChatGroup *> *groups __attribute__((swift_name("groups")));
@property (readonly) BOOL hasArchived __attribute__((swift_name("hasArchived")));
@property (readonly) NSArray<FonebrewCoreUiPicture *> *pictures __attribute__((swift_name("pictures")));
@property (readonly) NSArray<NSString *> *projects __attribute__((swift_name("projects")));
@property (readonly) NSString *sort __attribute__((swift_name("sort")));
@property (readonly) NSString *tab __attribute__((swift_name("tab")));
@property (readonly) NSString * _Nullable tag __attribute__((swift_name("tag")));
@property (readonly) NSArray<NSString *> *tags __attribute__((swift_name("tags")));
@property (readonly) NSArray<FonebrewCoreUiTidy *> *tidy __attribute__((swift_name("tidy")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ChecksState")))
@interface FonebrewCoreChecksState : FonebrewCoreBase
- (instancetype)initWithProject:(NSString * _Nullable)project checks:(NSArray<FonebrewCoreUiCheck *> *)checks line:(NSString *)line __attribute__((swift_name("init(project:checks:line:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiCheck *> *checks __attribute__((swift_name("checks")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) NSString * _Nullable project __attribute__((swift_name("project")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("CiState")))
@interface FonebrewCoreCiState : FonebrewCoreBase
- (instancetype)initWithHostId:(NSString * _Nullable)hostId workflows:(NSArray<FonebrewCoreUiRow *> *)workflows runs:(NSArray<FonebrewCoreUiCiRun *> *)runs note:(NSString * _Nullable)note busy:(BOOL)busy __attribute__((swift_name("init(hostId:workflows:runs:note:busy:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) NSString * _Nullable hostId __attribute__((swift_name("hostId")));
@property (readonly) NSString * _Nullable note __attribute__((swift_name("note")));
@property (readonly) NSArray<FonebrewCoreUiCiRun *> *runs __attribute__((swift_name("runs")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *workflows __attribute__((swift_name("workflows")));
@end


/** Projects on this phone, over https Git: files, changes, the agent, and what the Git host builds and tests. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("DevelopRoom")))
@interface FonebrewCoreDevelopRoom : FonebrewCoreBase
- (void)addBranchName:(NSString *)name __attribute__((swift_name("addBranch(name:)")));
- (void)addFileName:(NSString *)name __attribute__((swift_name("addFile(name:)")));
- (void)addFolderName:(NSString *)name __attribute__((swift_name("addFolder(name:)")));
- (void)answerAgentYes:(BOOL)yes __attribute__((swift_name("answerAgent(yes:)")));

/** Puts a check to the model, in a new chat. */
- (void)askCheckId:(NSString *)id __attribute__((swift_name("askCheck(id:)")));
- (void)cancel __attribute__((swift_name("cancel()")));
- (void)clearAgent __attribute__((swift_name("clearAgent()")));
- (void)clearMessage __attribute__((swift_name("clearMessage()")));
- (void)cloneAddress:(NSString *)address __attribute__((swift_name("clone(address:)")));
- (void)close __attribute__((swift_name("close()")));
- (void)closeFile __attribute__((swift_name("closeFile()")));
- (void)commitMessage:(NSString *)message __attribute__((swift_name("commit(message:)")));
- (void)deleteId:(NSString *)id __attribute__((swift_name("delete(id:)")));

/** What a changed file looked like before, against now. */
- (void)diffPath:(NSString *)path then:(void (^)(FonebrewCoreUiFileDiff *))then __attribute__((swift_name("diff(path:then:)")));
- (void)discardPath:(NSString *)path __attribute__((swift_name("discard(path:)")));
- (void)dropRecovered __attribute__((swift_name("dropRecovered()")));
- (void)fetch __attribute__((swift_name("fetch()")));
- (FonebrewCoreUiOpenFile * _Nullable)file __attribute__((swift_name("file()")));
- (void)findWords:(NSString *)words then:(void (^)(NSArray<FonebrewCoreUiRow *> *))then __attribute__((swift_name("find(words:then:)")));
- (void)finishMerge __attribute__((swift_name("finishMerge()")));
- (void)goToFolder:(NSString *)folder __attribute__((swift_name("goTo(folder:)")));

/** Keeps the files that are on, and puts the others back as they were. */
- (void)keepChanges __attribute__((swift_name("keepChanges()")));
- (void)keepFilePath:(NSString *)path on:(BOOL)on __attribute__((swift_name("keepFile(path:on:)")));
- (void)keepWords __attribute__((swift_name("keepWords()")));
- (void)leaveMerge __attribute__((swift_name("leaveMerge()")));
- (void)lookHostId:(NSString *)hostId __attribute__((swift_name("look(hostId:)")));
- (void)markId:(NSString *)id status:(NSString *)status __attribute__((swift_name("mark(id:status:)")));
- (void)openId:(NSString *)id __attribute__((swift_name("open(id:)")));
- (void)openFilePath:(NSString *)path line:(int32_t)line __attribute__((swift_name("openFile(path:line:)")));
- (NSArray<FonebrewCoreUiPainted *> *)paintPath:(NSString *)path text:(NSString *)text __attribute__((swift_name("paint(path:text:)")));
- (void)practise __attribute__((swift_name("practise()")));
- (void)pull __attribute__((swift_name("pull()")));
- (void)push __attribute__((swift_name("push()")));
- (void)pushToAddress:(NSString *)address __attribute__((swift_name("pushTo(address:)")));
- (NSString * _Nullable)redo __attribute__((swift_name("redo()")));
- (void)renamePath:(NSString *)path name:(NSString *)name __attribute__((swift_name("rename(path:name:)")));

/** Starts a workflow on the host. It runs on the host's machines, never on this device. */
- (void)runWorkflow:(NSString *)workflow __attribute__((swift_name("run(workflow:)")));

/** Saves the open file. Answers null when it is saved, and otherwise what to do about it. */
- (NSString * _Nullable)saveFileOver:(BOOL)over __attribute__((swift_name("saveFile(over:)")));
- (void)setAgentWithoutAsking:(BOOL)withoutAsking ownBranch:(BOOL)ownBranch judge:(BOOL)judge limit:(NSString *)limit noLimit:(BOOL)noLimit __attribute__((swift_name("setAgent(withoutAsking:ownBranch:judge:limit:noLimit:)")));
- (void)settlePath:(NSString *)path mine:(BOOL)mine __attribute__((swift_name("settle(path:mine:)")));
- (void)stagePath:(NSString *)path on:(BOOL)on __attribute__((swift_name("stage(path:on:)")));
- (void)stageAll __attribute__((swift_name("stageAll()")));
- (void)startName:(NSString *)name starter:(NSString *)starter __attribute__((swift_name("start(name:starter:)")));
- (void)stopAgent __attribute__((swift_name("stopAgent()")));
- (void)switchToBranch:(NSString *)branch __attribute__((swift_name("switchTo(branch:)")));
- (void)takeRecovered __attribute__((swift_name("takeRecovered()")));
- (void)trashPath:(NSString *)path __attribute__((swift_name("trash(path:)")));
- (void)typeText:(NSString *)text __attribute__((swift_name("type(text:)")));
- (NSString * _Nullable)undo __attribute__((swift_name("undo()")));
- (void)undoTrash __attribute__((swift_name("undoTrash()")));
- (void)up __attribute__((swift_name("up()")));

/** Puts the agent to work on the open project. Answers what is missing, or null once it has begun. */
- (NSString * _Nullable)workGoal:(NSString *)goal modelId:(NSString *)modelId steps:(int32_t)steps __attribute__((swift_name("work(goal:modelId:steps:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreAgentState *> *agent __attribute__((swift_name("agent")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreCiState *> *builds __attribute__((swift_name("builds")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreChecksState *> *checks __attribute__((swift_name("checks")));
@property (readonly) NSString * _Nullable defaultModel __attribute__((swift_name("defaultModel")));
@property (readonly) BOOL isPractice __attribute__((swift_name("isPractice")));
@property (readonly) NSString *practiceGoal __attribute__((swift_name("practiceGoal")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *starters __attribute__((swift_name("starters")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreDevelopState *> *state __attribute__((swift_name("state")));
@property (readonly) BOOL unsaved __attribute__((swift_name("unsaved")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("DevelopState")))
@interface FonebrewCoreDevelopState : FonebrewCoreBase
- (instancetype)initWithProjects:(NSArray<FonebrewCoreUiRow *> *)projects openId:(NSString * _Nullable)openId name:(NSString *)name branch:(NSString *)branch sync:(NSString * _Nullable)sync busy:(NSString * _Nullable)busy message:(NSString * _Nullable)message folder:(NSString *)folder files:(NSArray<FonebrewCoreUiFile *> *)files changes:(NSArray<FonebrewCoreUiChange *> *)changes branches:(NSArray<FonebrewCoreUiRow *> *)branches clashes:(NSArray<FonebrewCoreUiClash *> *)clashes merging:(BOOL)merging file:(NSString * _Nullable)file hasRemote:(BOOL)hasRemote undoDelete:(NSString * _Nullable)undoDelete named:(BOOL)named __attribute__((swift_name("init(projects:openId:name:branch:sync:busy:message:folder:files:changes:branches:clashes:merging:file:hasRemote:undoDelete:named:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *branch __attribute__((swift_name("branch")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *branches __attribute__((swift_name("branches")));
@property (readonly) NSString * _Nullable busy __attribute__((swift_name("busy")));
@property (readonly) NSArray<FonebrewCoreUiChange *> *changes __attribute__((swift_name("changes")));
@property (readonly) NSArray<FonebrewCoreUiClash *> *clashes __attribute__((swift_name("clashes")));
@property (readonly) NSString * _Nullable file __attribute__((swift_name("file")));
@property (readonly) NSArray<FonebrewCoreUiFile *> *files __attribute__((swift_name("files")));
@property (readonly) NSString *folder __attribute__((swift_name("folder")));
@property (readonly) BOOL hasRemote __attribute__((swift_name("hasRemote")));
@property (readonly) BOOL merging __attribute__((swift_name("merging")));
@property (readonly) NSString * _Nullable message __attribute__((swift_name("message")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL named __attribute__((swift_name("named")));
@property (readonly) NSString * _Nullable openId __attribute__((swift_name("openId")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *projects __attribute__((swift_name("projects")));
@property (readonly) NSString * _Nullable sync __attribute__((swift_name("sync")));
@property (readonly) NSString * _Nullable undoDelete __attribute__((swift_name("undoDelete")));
@end


/** Speaking instead of typing. [words] gets everything heard so far; [ended] gets what went wrong, or null. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Dictation")))
@interface FonebrewCoreDictation : FonebrewCoreBase
- (void)beginWords:(void (^)(NSString *))words ended:(void (^)(NSString * _Nullable))ended __attribute__((swift_name("begin(words:ended:)")));
- (void)end __attribute__((swift_name("end()")));
@property (readonly) BOOL on __attribute__((swift_name("on")));
@end


/** Documents kept on this phone, and the loops made from them. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("DocumentsRoom")))
@interface FonebrewCoreDocumentsRoom : FonebrewCoreBase

/** Reads a file picked on this phone and keeps its text. [then] gets the document's id. */
- (void)addPath:(NSString *)path name:(NSString *)name then:(void (^)(NSString *))then __attribute__((swift_name("add(path:name:then:)")));
- (void)addTextText:(NSString *)text then:(void (^)(NSString *))then __attribute__((swift_name("addText(text:then:)")));
- (void)close __attribute__((swift_name("close()")));

/** A loop with the shape of a method somebody described. */
- (void)describeText:(NSString *)text then:(void (^)(NSString *))then __attribute__((swift_name("describe(text:then:)")));
- (void)keepId:(int32_t)id __attribute__((swift_name("keep(id:)")));

/** Makes the picked loops; [then] gets how many. */
- (void)makeThen:(void (^)(FonebrewCoreInt *))then __attribute__((swift_name("make(then:)")));
- (void)openId:(NSString *)id __attribute__((swift_name("open(id:)")));
- (void)pickId:(int32_t)id __attribute__((swift_name("pick(id:)")));
- (void)removeId:(NSString *)id __attribute__((swift_name("remove(id:)")));
- (void)startOver __attribute__((swift_name("startOver()")));
- (void)stop __attribute__((swift_name("stop()")));
- (void)suggestWish:(NSString *)wish __attribute__((swift_name("suggest(wish:)")));
- (void)useModelId:(NSString *)id __attribute__((swift_name("useModel(id:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreDocumentsState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("DocumentsState")))
@interface FonebrewCoreDocumentsState : FonebrewCoreBase
- (instancetype)initWithAll:(NSArray<FonebrewCoreUiRow *> *)all adding:(NSString * _Nullable)adding problem:(NSString * _Nullable)problem openId:(NSString * _Nullable)openId title:(NSString *)title size:(NSString *)size procedures:(NSArray<FonebrewCoreUiProposal *> *)procedures proposals:(NSArray<FonebrewCoreUiProposal *> *)proposals read:(NSString * _Nullable)read model:(FonebrewCoreUiModel * _Nullable)model saying:(NSString * _Nullable)saying planProblem:(NSString * _Nullable)planProblem planned:(BOOL)planned __attribute__((swift_name("init(all:adding:problem:openId:title:size:procedures:proposals:read:model:saying:planProblem:planned:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable adding __attribute__((swift_name("adding")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *all __attribute__((swift_name("all")));
@property (readonly) FonebrewCoreUiModel * _Nullable model __attribute__((swift_name("model")));
@property (readonly) NSString * _Nullable openId __attribute__((swift_name("openId")));
@property (readonly) NSString * _Nullable planProblem __attribute__((swift_name("planProblem")));
@property (readonly) BOOL planned __attribute__((swift_name("planned")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSArray<FonebrewCoreUiProposal *> *procedures __attribute__((swift_name("procedures")));
@property (readonly) NSArray<FonebrewCoreUiProposal *> *proposals __attribute__((swift_name("proposals")));
@property (readonly) NSString * _Nullable read __attribute__((swift_name("read")));
@property (readonly) NSString * _Nullable saying __attribute__((swift_name("saying")));
@property (readonly) NSString *size __attribute__((swift_name("size")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("EditState")))
@interface FonebrewCoreEditState : FonebrewCoreBase
- (instancetype)initWithLoopId:(NSString * _Nullable)loopId name:(NSString *)name objective:(NSString *)objective steps:(NSArray<FonebrewCoreUiStep *> *)steps loose:(NSArray<FonebrewCoreUiStep *> *)loose changed:(BOOL)changed canUndo:(BOOL)canUndo __attribute__((swift_name("init(loopId:name:objective:steps:loose:changed:canUndo:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL canUndo __attribute__((swift_name("canUndo")));
@property (readonly) BOOL changed __attribute__((swift_name("changed")));
@property (readonly) NSString * _Nullable loopId __attribute__((swift_name("loopId")));
@property (readonly) NSArray<FonebrewCoreUiStep *> *loose __attribute__((swift_name("loose")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *objective __attribute__((swift_name("objective")));
@property (readonly) NSArray<FonebrewCoreUiStep *> *steps __attribute__((swift_name("steps")));
@end


/** What a screen shows, now and each time it changes. SwiftUI holds one per room; [watch] always answers on the main thread. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Feed")))
@interface FonebrewCoreFeed<S> : FonebrewCoreBase
- (FonebrewCoreWatch *)watchEach:(void (^)(S))each __attribute__((swift_name("watch(each:)")));
@property (readonly) S now __attribute__((swift_name("now")));
@end


/**
 * The whole app behind the iPhone's screens. One of these lives as long as the app does; each room asks it for
 * the part it shows. Everything here is called from, and answers on, the main thread.
 *
 * [files] is kept, [cache] may be cleared by iOS, [assets] is the folder of lists and templates inside the app.
 */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Fonebrew")))
@interface FonebrewCoreFonebrew : FonebrewCoreBase
- (instancetype)initWithFiles:(NSString *)files cache:(NSString *)cache assets:(NSString *)assets version:(NSString *)version __attribute__((swift_name("init(files:cache:assets:version:)"))) __attribute__((objc_designated_initializer));
@property (class, readonly, getter=companion) FonebrewCoreFonebrewCompanion *companion __attribute__((swift_name("companion")));
- (FonebrewCoreDictation *)dictationEars:(id<FonebrewCoreVoiceEars>)ears __attribute__((swift_name("dictation(ears:)")));

/** Hears of what finishes or waits for an answer. The screens' side decides whether anybody is looking. [tell] gets a title, a line, and what a locked phone may show. */
- (void)hearOfWorkTell:(void (^)(NSString *, NSString *, NSString *))tell __attribute__((swift_name("hearOfWork(tell:)")));
- (void)heardNotice __attribute__((swift_name("heardNotice()")));

/** Does what is due: a copy to Git, a loop with a time. iOS wakes the app for this now and then; [done] says it may sleep again. */
- (void)lookInDone:(void (^)(void))done __attribute__((swift_name("lookIn(done:)")));

/** The parts that work while no screen asks for them. Called once, after the first screen is up. */
- (void)start __attribute__((swift_name("start()")));
- (FonebrewCoreTalkRoom *)talkEars:(id<FonebrewCoreVoiceEars>)ears mouth:(id<FonebrewCoreVoiceMouth>)mouth __attribute__((swift_name("talk(ears:mouth:)")));
@property (readonly) FonebrewCoreChatRoom *chat __attribute__((swift_name("chat")));
@property (readonly) FonebrewCoreChatsRoom *chats __attribute__((swift_name("chats")));
@property (readonly) FonebrewCoreDevelopRoom *develop __attribute__((swift_name("develop")));
@property (readonly) FonebrewCoreDocumentsRoom *documents __attribute__((swift_name("documents")));
@property (readonly) FonebrewCoreIncognitoRoom *incognito __attribute__((swift_name("incognito")));
@property (readonly) FonebrewCoreLoopsRoom *loops __attribute__((swift_name("loops")));
@property (readonly) FonebrewCoreModelsRoom *models __attribute__((swift_name("models")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreFonebrewSaid *> *notice __attribute__((swift_name("notice")));
@property (readonly) FonebrewCoreRunsRoom *runs __attribute__((swift_name("runs")));
@property (readonly) FonebrewCoreSearchRoom *search __attribute__((swift_name("search")));
@property (readonly) FonebrewCoreSettingsRoom *settings __attribute__((swift_name("settings")));
@property (readonly) FonebrewCoreTodoRoom *todo __attribute__((swift_name("todo")));
@property (readonly) FonebrewCoreTreeRoom *tree __attribute__((swift_name("tree")));
@property (readonly) NSString *version __attribute__((swift_name("version")));
@property (readonly) FonebrewCoreVoicesRoom *voices __attribute__((swift_name("voices")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Fonebrew.Companion")))
@interface FonebrewCoreFonebrewCompanion : FonebrewCoreBase
+ (instancetype)alloc __attribute__((unavailable));
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
+ (instancetype)companion __attribute__((swift_name("init()")));
@property (class, readonly, getter=shared) FonebrewCoreFonebrewCompanion *shared __attribute__((swift_name("shared")));

/** For tests and for the pictures of the app: a model that repeats what it is told. Set before the app is made. */
- (void)withStandInModelOn:(BOOL)on __attribute__((swift_name("withStandInModel(on:)")));
@end


/** One line for the bottom of whatever is on screen, such as why something didn't work. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Fonebrew.Said")))
@interface FonebrewCoreFonebrewSaid : FonebrewCoreBase
- (instancetype)initWithLine:(NSString * _Nullable)line turn:(int32_t)turn __attribute__((swift_name("init(line:turn:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable line __attribute__((swift_name("line")));
@property (readonly) int32_t turn __attribute__((swift_name("turn")));
@end


/** Where the ears say what they heard. [failed] takes "ears", "language", "microphone" or "hearing". */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Hearing")))
@interface FonebrewCoreHearing : FonebrewCoreBase
- (void)failedWhy:(NSString *)why __attribute__((swift_name("failed(why:)")));
- (void)finishedText:(NSString *)text __attribute__((swift_name("finished(text:)")));
- (void)partlyText:(NSString *)text __attribute__((swift_name("partly(text:)")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("IncognitoRoom")))
@interface FonebrewCoreIncognitoRoom : FonebrewCoreBase
- (void)again __attribute__((swift_name("again()")));
- (void)close __attribute__((swift_name("close()")));
- (void)draftText:(NSString *)text __attribute__((swift_name("draft(text:)")));
- (void)open __attribute__((swift_name("open()")));
- (void)send __attribute__((swift_name("send()")));
- (void)stop __attribute__((swift_name("stop()")));
- (void)useModelId:(NSString *)modelId __attribute__((swift_name("use(modelId:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreIncognitoState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("IncognitoState")))
@interface FonebrewCoreIncognitoState : FonebrewCoreBase
- (instancetype)initWithOpen:(BOOL)open model:(NSString *)model cloud:(BOOL)cloud modelId:(NSString * _Nullable)modelId turns:(NSArray<FonebrewCoreUiPrivateTurn *> *)turns draft:(NSString *)draft writing:(BOOL)writing problem:(NSString * _Nullable)problem __attribute__((swift_name("init(open:model:cloud:modelId:turns:draft:writing:problem:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString *draft __attribute__((swift_name("draft")));
@property (readonly) NSString *model __attribute__((swift_name("model")));
@property (readonly) NSString * _Nullable modelId __attribute__((swift_name("modelId")));
@property (readonly) BOOL open __attribute__((swift_name("open")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSArray<FonebrewCoreUiPrivateTurn *> *turns __attribute__((swift_name("turns")));
@property (readonly) BOOL writing __attribute__((swift_name("writing")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("LlamaAsk")))
@interface FonebrewCoreLlamaAsk : FonebrewCoreBase
@property (readonly) NSString * _Nullable grammar __attribute__((swift_name("grammar")));
@property (readonly) NSString * _Nullable loadPath __attribute__((swift_name("loadPath")));
@property (readonly) int32_t maxTokens __attribute__((swift_name("maxTokens")));
@property (readonly) float minP __attribute__((swift_name("minP")));
@property (readonly) float repeatPenalty __attribute__((swift_name("repeatPenalty")));
@property (readonly) NSString * _Nullable savePath __attribute__((swift_name("savePath")));
@property (readonly) float temperature __attribute__((swift_name("temperature")));
@property (readonly) int32_t topK __attribute__((swift_name("topK")));
@property (readonly) float topP __attribute__((swift_name("topP")));
@end


/** llama.cpp, as the app's Swift side offers it. Every call but [stop] comes from one background thread at a time. */
__attribute__((swift_name("LlamaHost")))
@protocol FonebrewCoreLlamaHost
@required
- (int32_t)countHandle:(int64_t)handle text:(NSString *)text __attribute__((swift_name("count(handle:text:)")));
- (void)freeHandle:(int64_t)handle __attribute__((swift_name("free(handle:)")));

/** Blocks until the reply is over. Answers what went wrong, or null. */
- (NSString * _Nullable)generateHandle:(int64_t)handle roles:(NSArray<NSString *> *)roles contents:(NSArray<NSString *> *)contents ask:(FonebrewCoreLlamaAsk *)ask onPiece:(id<FonebrewCoreLlamaPieces>)onPiece __attribute__((swift_name("generate(handle:roles:contents:ask:onPiece:)")));
- (int64_t)loadPath:(NSString *)path context:(int32_t)context __attribute__((swift_name("load(path:context:)")));
- (void)stopHandle:(int64_t)handle __attribute__((swift_name("stop(handle:)")));
@end

__attribute__((swift_name("LlamaPieces")))
@protocol FonebrewCoreLlamaPieces
@required
- (void)pieceText:(NSString *)text logprob:(float)logprob entropy:(float)entropy __attribute__((swift_name("piece(text:logprob:entropy:)")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("LoopsRoom")))
@interface FonebrewCoreLoopsRoom : FonebrewCoreBase

/** Puts a new step after [id], on the way that went on from there. */
- (NSString *)addAfterId:(NSString *)id __attribute__((swift_name("addAfter(id:)")));
- (void)answerYes:(BOOL)yes __attribute__((swift_name("answer(yes:)")));
- (void)bringInPath:(NSString *)path then:(void (^)(NSString *))then __attribute__((swift_name("bringIn(path:then:)")));
- (void)clearRun __attribute__((swift_name("clearRun()")));
- (void)deleteId:(NSString *)id __attribute__((swift_name("delete(id:)")));
- (void)drawNew __attribute__((swift_name("drawNew()")));
- (void)duplicateId:(NSString *)id __attribute__((swift_name("duplicate(id:)")));
- (void)editId:(NSString *)id __attribute__((swift_name("edit(id:)")));

/** Writes a loop as a file to share, and answers its path. */
- (void)exportId:(NSString *)id signed:(BOOL)signed_ then:(void (^)(NSString *))then __attribute__((swift_name("export(id:signed:then:)")));
- (void)fromTemplateAsset:(NSString *)asset then:(void (^)(NSString *))then __attribute__((swift_name("fromTemplate(asset:then:)")));
- (void)leaveEdit __attribute__((swift_name("leaveEdit()")));

/** What a loop file holds and what it can reach, before any of it is kept. */
- (FonebrewCoreUiImport *)lookPath:(NSString *)path __attribute__((swift_name("look(path:)")));
- (void)moveUpId:(NSString *)id __attribute__((swift_name("moveUp(id:)")));
- (void)noTimingId:(NSString *)id __attribute__((swift_name("noTiming(id:)")));
- (void)pull __attribute__((swift_name("pull()")));
- (void)push __attribute__((swift_name("push()")));
- (void)removeStepId:(NSString *)id __attribute__((swift_name("removeStep(id:)")));
- (void)renameName:(NSString *)name __attribute__((swift_name("rename(name:)")));
- (NSString * _Nullable)save __attribute__((swift_name("save()")));
- (void)setObjectiveText:(NSString *)text __attribute__((swift_name("setObjective(text:)")));
- (void)setStepId:(NSString *)id name:(NSString *)name told:(NSString *)told modelId:(NSString * _Nullable)modelId __attribute__((swift_name("setStep(id:name:told:modelId:)")));

/** Answers what is still missing, or null when it is kept. [day] counts from today. */
- (NSString * _Nullable)setTimingId:(NSString *)id every:(NSString *)every day:(int32_t)day hour:(int32_t)hour minute:(int32_t)minute values:(NSDictionary<NSString *, NSString *> *)values limit:(NSString *)limit __attribute__((swift_name("setTiming(id:every:day:hour:minute:values:limit:)")));
- (FonebrewCoreUiRunSheet * _Nullable)sheetId:(NSString *)id values:(NSDictionary<NSString *, NSString *> *)values __attribute__((swift_name("sheet(id:values:)")));

/** Starts it, or answers why it didn't. The agreement covers just what the sheet showed. */
- (NSString * _Nullable)startId:(NSString *)id values:(NSDictionary<NSString *, NSString *> *)values agreed:(BOOL)agreed steps:(NSString *)steps minutes:(NSString *)minutes limit:(NSString *)limit noLimit:(BOOL)noLimit judge:(BOOL)judge __attribute__((swift_name("start(id:values:agreed:steps:minutes:limit:noLimit:judge:)")));
- (void)stop __attribute__((swift_name("stop()")));
- (FonebrewCoreUiTiming * _Nullable)timingId:(NSString *)id __attribute__((swift_name("timing(id:)")));

/** Walks through it with no model and no cost. */
- (void)tryOutId:(NSString *)id values:(NSDictionary<NSString *, NSString *> *)values then:(void (^)(FonebrewCoreUiTrial *))then __attribute__((swift_name("tryOut(id:values:then:)")));
- (void)undo __attribute__((swift_name("undo()")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreEditState *> *edit __attribute__((swift_name("edit")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *everyChoices __attribute__((swift_name("everyChoices")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreLoopsState *> *state __attribute__((swift_name("state")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *templates __attribute__((swift_name("templates")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("LoopsState")))
@interface FonebrewCoreLoopsState : FonebrewCoreBase
- (instancetype)initWithLoops:(NSArray<FonebrewCoreUiLoop *> *)loops run:(FonebrewCoreUiRun * _Nullable)run canMake:(BOOL)canMake hosts:(BOOL)hosts syncing:(NSString * _Nullable)syncing __attribute__((swift_name("init(loops:run:canMake:hosts:syncing:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL canMake __attribute__((swift_name("canMake")));
@property (readonly) BOOL hosts __attribute__((swift_name("hosts")));
@property (readonly) NSArray<FonebrewCoreUiLoop *> *loops __attribute__((swift_name("loops")));
@property (readonly) FonebrewCoreUiRun * _Nullable run __attribute__((swift_name("run")));
@property (readonly) NSString * _Nullable syncing __attribute__((swift_name("syncing")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ModelsRoom")))
@interface FonebrewCoreModelsRoom : FonebrewCoreBase

/** What a provider says it has. [then] gets the list, or why there is none. */
- (void)askKind:(NSString *)kind address:(NSString *)address key:(NSString *)key then:(void (^)(NSArray<FonebrewCoreUiRow *> *, NSString * _Nullable))then __attribute__((swift_name("ask(kind:address:key:then:)")));
- (void)askFirstOn:(BOOL)on __attribute__((swift_name("askFirst(on:)")));

/** Takes in a model file picked on this phone. */
- (void)bringInPath:(NSString *)path name:(NSString *)name __attribute__((swift_name("bringIn(path:name:)")));
- (void)cancelId:(NSString *)id __attribute__((swift_name("cancel(id:)")));
- (void)chooseId:(NSString *)id __attribute__((swift_name("choose(id:)")));
- (void)deleteName:(NSString *)name __attribute__((swift_name("delete(name:)")));
- (void)describeId:(NSString *)id goodAt:(NSString *)goodAt __attribute__((swift_name("describe(id:goodAt:)")));
- (void)freeSoonerId:(NSString *)id __attribute__((swift_name("freeSooner(id:)")));

/** Gets a model from the shelf, by its id. Nothing is sent but the name of the file. */
- (void)getId:(NSString *)id __attribute__((swift_name("get(id:)")));
- (BOOL)getFromAddress:(NSString *)address __attribute__((swift_name("getFrom(address:)")));
- (void)letPhoneChooseOn:(BOOL)on __attribute__((swift_name("letPhoneChoose(on:)")));
- (void)newestFree __attribute__((swift_name("newestFree()")));
- (void)newestList __attribute__((swift_name("newestList()")));
- (void)offerFreeOn:(BOOL)on __attribute__((swift_name("offerFree(on:)")));
- (void)pauseId:(NSString *)id __attribute__((swift_name("pause(id:)")));
- (void)removeId:(NSString *)id __attribute__((swift_name("remove(id:)")));
- (void)resumeId:(NSString *)id __attribute__((swift_name("resume(id:)")));

/** An empty [id] adds one. An empty [key] keeps the key there is, as long as the address is the same. Answers what is wrong, or null. */
- (NSString * _Nullable)saveId:(NSString *)id name:(NSString *)name kind:(NSString *)kind address:(NSString *)address model:(NSString *)model window:(int32_t)window sees:(BOOL)sees key:(NSString *)key __attribute__((swift_name("save(id:name:kind:address:model:window:sees:key:)")));

/** The most tokens a provider may use in a month; empty for no limit. */
- (void)setMonthlyId:(NSString *)id tokens:(NSString *)tokens __attribute__((swift_name("setMonthly(id:tokens:)")));
- (void)takePartId:(NSString *)id on:(BOOL)on __attribute__((swift_name("takePart(id:on:)")));
- (void)toggleFreeId:(NSString *)id __attribute__((swift_name("toggleFree(id:)")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *kinds __attribute__((swift_name("kinds")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *known __attribute__((swift_name("known")));
@property (readonly) NSString *listAddress __attribute__((swift_name("listAddress")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreModelsState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ModelsState")))
@interface FonebrewCoreModelsState : FonebrewCoreBase
- (instancetype)initWithSizes:(NSArray<FonebrewCoreUiSize *> *)sizes shortage:(NSString * _Nullable)shortage live:(FonebrewCoreUiDownload * _Nullable)live choices:(NSArray<FonebrewCoreUiModel *> *)choices shelf:(NSArray<FonebrewCoreUiShelfModel *> *)shelf here:(NSArray<FonebrewCoreUiLocal *> *)here memory:(NSString *)memory providers:(NSArray<FonebrewCoreUiProvider *> *)providers chooses:(BOOL)chooses asksFirst:(BOOL)asksFirst whoChooses:(NSString * _Nullable)whoChooses seats:(NSArray<FonebrewCoreUiSeat *> *)seats freeOn:(BOOL)freeOn freeLine:(NSString *)freeLine free:(NSArray<FonebrewCoreUiFree *> *)free freeStart:(NSArray<FonebrewCoreUiFree *> *)freeStart listDated:(NSString * _Nullable)listDated said:(NSString * _Nullable)said __attribute__((swift_name("init(sizes:shortage:live:choices:shelf:here:memory:providers:chooses:asksFirst:whoChooses:seats:freeOn:freeLine:free:freeStart:listDated:said:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL asksFirst __attribute__((swift_name("asksFirst")));
@property (readonly) NSArray<FonebrewCoreUiModel *> *choices __attribute__((swift_name("choices")));
@property (readonly) BOOL chooses __attribute__((swift_name("chooses")));
@property (readonly) NSArray<FonebrewCoreUiFree *> *free __attribute__((swift_name("free")));
@property (readonly) NSString *freeLine __attribute__((swift_name("freeLine")));
@property (readonly) BOOL freeOn __attribute__((swift_name("freeOn")));
@property (readonly) NSArray<FonebrewCoreUiFree *> *freeStart __attribute__((swift_name("freeStart")));
@property (readonly) NSArray<FonebrewCoreUiLocal *> *here __attribute__((swift_name("here")));
@property (readonly) NSString * _Nullable listDated __attribute__((swift_name("listDated")));
@property (readonly) FonebrewCoreUiDownload * _Nullable live __attribute__((swift_name("live")));
@property (readonly) NSString *memory __attribute__((swift_name("memory")));
@property (readonly) NSArray<FonebrewCoreUiProvider *> *providers __attribute__((swift_name("providers")));
@property (readonly) NSString * _Nullable said __attribute__((swift_name("said")));
@property (readonly) NSArray<FonebrewCoreUiSeat *> *seats __attribute__((swift_name("seats")));
@property (readonly) NSArray<FonebrewCoreUiShelfModel *> *shelf __attribute__((swift_name("shelf")));
@property (readonly) NSString * _Nullable shortage __attribute__((swift_name("shortage")));
@property (readonly) NSArray<FonebrewCoreUiSize *> *sizes __attribute__((swift_name("sizes")));
@property (readonly) NSString * _Nullable whoChooses __attribute__((swift_name("whoChooses")));
@end


/** iOS's own speech recogniser, on this device only. Answers on the main thread. */
__attribute__((swift_name("VoiceEars")))
@protocol FonebrewCoreVoiceEars
@required
- (void)listenTo:(FonebrewCoreHearing *)to __attribute__((swift_name("listen(to:)")));
- (void)stop __attribute__((swift_name("stop()")));
@end


/** iOS's recogniser, told to work on this device or not at all. It stops by itself after a pause. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("PhoneEars")))
@interface FonebrewCorePhoneEars : FonebrewCoreBase <FonebrewCoreVoiceEars>

/** iOS's recogniser, told to work on this device or not at all. It stops by itself after a pause. */
- (instancetype)init __attribute__((swift_name("init()"))) __attribute__((objc_designated_initializer));

/** iOS's recogniser, told to work on this device or not at all. It stops by itself after a pause. */
+ (instancetype)new __attribute__((availability(swift, unavailable, message="use object initializers instead")));
- (void)listenTo:(FonebrewCoreHearing *)to __attribute__((swift_name("listen(to:)")));
- (void)stop __attribute__((swift_name("stop()")));
@end

__attribute__((swift_name("VoiceMouth")))
@protocol FonebrewCoreVoiceMouth
@required
- (void)hush __attribute__((swift_name("hush()")));
- (void)saySentence:(NSString *)sentence started:(void (^)(void))started ended:(void (^)(void))ended __attribute__((swift_name("say(sentence:started:ended:)")));
@end


/** iOS's own voice, on this device. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("PhoneMouth")))
@interface FonebrewCorePhoneMouth : FonebrewCoreBase <FonebrewCoreVoiceMouth>

/** iOS's own voice, on this device. */
- (instancetype)init __attribute__((swift_name("init()"))) __attribute__((objc_designated_initializer));

/** iOS's own voice, on this device. */
+ (instancetype)new __attribute__((availability(swift, unavailable, message="use object initializers instead")));
- (void)hush __attribute__((swift_name("hush()")));

/** Reads a whole answer aloud. [ended] is called when it is over, and not after [hush]. */
- (void)readText:(NSString *)text ended:(void (^)(void))ended __attribute__((swift_name("read(text:ended:)")));
- (void)saySentence:(NSString *)sentence started:(void (^)(void))started ended:(void (^)(void))ended __attribute__((swift_name("say(sentence:started:ended:)")));
@end


/** What ran, and where: each run of a loop or the agent, kept in an open file. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("RunsRoom")))
@interface FonebrewCoreRunsRoom : FonebrewCoreBase

/** Brings in a session from Claude Code, Codex or another Fonebrew. */
- (void)bringInPath:(NSString *)path then:(void (^)(NSString *))then __attribute__((swift_name("bringIn(path:then:)")));
- (void)carryOnId:(NSString *)id then:(void (^)(void))then __attribute__((swift_name("carryOn(id:then:)")));
- (void)deleteId:(NSString *)id __attribute__((swift_name("delete(id:)")));
- (void)openId:(NSString *)id then:(void (^)(FonebrewCoreUiRecord *))then __attribute__((swift_name("open(id:then:)")));
- (void)refresh __attribute__((swift_name("refresh()")));
- (void)saveId:(NSString *)id withWords:(BOOL)withWords then:(void (^)(NSString *))then __attribute__((swift_name("save(id:withWords:then:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreRunsState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("RunsState")))
@interface FonebrewCoreRunsState : FonebrewCoreBase
- (instancetype)initWithRuns:(NSArray<FonebrewCoreUiRow *> *)runs loaded:(BOOL)loaded __attribute__((swift_name("init(runs:loaded:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL loaded __attribute__((swift_name("loaded")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *runs __attribute__((swift_name("runs")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("SearchRoom")))
@interface FonebrewCoreSearchRoom : FonebrewCoreBase

/** Asks a model to answer from what is on this phone, saying where each part came from. */
- (void)ask __attribute__((swift_name("ask()")));
- (void)leaveAnswer __attribute__((swift_name("leaveAnswer()")));
- (void)typeText:(NSString *)text __attribute__((swift_name("type(text:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreSearchState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("SearchState")))
@interface FonebrewCoreSearchState : FonebrewCoreBase
- (instancetype)initWithWords:(NSString *)words hits:(NSArray<FonebrewCoreUiHit *> *)hits none:(BOOL)none canAsk:(BOOL)canAsk askWith:(NSString * _Nullable)askWith askCloud:(BOOL)askCloud answer:(FonebrewCoreUiAnswer * _Nullable)answer __attribute__((swift_name("init(words:hits:none:canAsk:askWith:askCloud:answer:)"))) __attribute__((objc_designated_initializer));
@property (readonly) FonebrewCoreUiAnswer * _Nullable answer __attribute__((swift_name("answer")));
@property (readonly) BOOL askCloud __attribute__((swift_name("askCloud")));
@property (readonly) NSString * _Nullable askWith __attribute__((swift_name("askWith")));
@property (readonly) BOOL canAsk __attribute__((swift_name("canAsk")));
@property (readonly) NSArray<FonebrewCoreUiHit *> *hits __attribute__((swift_name("hits")));
@property (readonly) BOOL none __attribute__((swift_name("none")));
@property (readonly) NSString *words __attribute__((swift_name("words")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("SettingsRoom")))
@interface FonebrewCoreSettingsRoom : FonebrewCoreBase
- (void)bringBackPath:(NSString *)path __attribute__((swift_name("bringBack(path:)")));
- (void)bringFromId:(NSString *)id __attribute__((swift_name("bringFrom(id:)")));
- (void)checkId:(NSString *)id __attribute__((swift_name("check(id:)")));
- (void)connectKind:(NSString *)kind address:(NSString *)address token:(NSString *)token repo:(NSString *)repo branch:(NSString *)branch __attribute__((swift_name("connect(kind:address:token:repo:branch:)")));

/** Bitbucket and plain addresses name one repository, so Git itself is asked. [then] gets what is wrong, or null. */
- (void)connectAddressKind:(NSString *)kind address:(NSString *)address user:(NSString *)user token:(NSString *)token then:(void (^)(NSString * _Nullable))then __attribute__((swift_name("connectAddress(kind:address:user:token:then:)")));
- (void)mapSeen __attribute__((swift_name("mapSeen()")));
- (void)noticesOn:(BOOL)on __attribute__((swift_name("notices(on:)")));
- (FonebrewCoreUiRow * _Nullable)priceProviderId:(NSString *)providerId __attribute__((swift_name("price(providerId:)")));
- (void)removeHostId:(NSString *)id __attribute__((swift_name("removeHost(id:)")));
- (void)removeLoginHost:(NSString *)host __attribute__((swift_name("removeLogin(host:)")));

/** Looks up what a token can reach. [then] gets the repositories, or why not. */
- (void)repositoriesKind:(NSString *)kind address:(NSString *)address token:(NSString *)token then:(void (^)(NSArray<FonebrewCoreUiRow *> *, NSString * _Nullable))then __attribute__((swift_name("repositories(kind:address:token:then:)")));

/** "", "DAY" or "WEEK". */
- (void)saveByItselfId:(NSString *)id every:(NSString *)every __attribute__((swift_name("saveByItself(id:every:)")));
- (void)saveChatsThen:(void (^)(NSString *))then __attribute__((swift_name("saveChats(then:)")));

/** Writes one file with everything in it, without any key, and gives its path to share or save. */
- (void)saveCopyThen:(void (^)(NSString *))then __attribute__((swift_name("saveCopy(then:)")));
- (void)saveLoginHost:(NSString *)host user:(NSString *)user secret:(NSString *)secret __attribute__((swift_name("saveLogin(host:user:secret:)")));
- (void)saveThereId:(NSString *)id __attribute__((swift_name("saveThere(id:)")));
- (void)seen __attribute__((swift_name("seen()")));
- (void)setCurrencyCode:(NSString *)code __attribute__((swift_name("setCurrency(code:)")));
- (void)setIdentityName:(NSString *)name email:(NSString *)email __attribute__((swift_name("setIdentity(name:email:)")));

/** "dark", "light" or "system". */
- (void)setLookMode:(NSString *)mode __attribute__((swift_name("setLook(mode:)")));
- (void)setSoundsOn:(BOOL)on __attribute__((swift_name("setSounds(on:)")));
- (void)showConfidenceOn:(BOOL)on __attribute__((swift_name("showConfidence(on:)")));
- (void)showCostsOn:(BOOL)on __attribute__((swift_name("showCosts(on:)")));
- (void)tidyOn:(BOOL)on __attribute__((swift_name("tidy(on:)")));
- (void)watchChatOn:(BOOL)on __attribute__((swift_name("watchChat(on:)")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *hostKinds __attribute__((swift_name("hostKinds")));
@property (readonly) NSString *promise __attribute__((swift_name("promise")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreSettingsState *> *state __attribute__((swift_name("state")));
@property (readonly) NSArray<FonebrewCoreUiUse *> *uses __attribute__((swift_name("uses")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("SettingsState")))
@interface FonebrewCoreSettingsState : FonebrewCoreBase
- (instancetype)initWithLook:(NSString *)look accent:(NSString *)accent sounds:(BOOL)sounds costs:(BOOL)costs confidence:(BOOL)confidence notices:(BOOL)notices tidies:(BOOL)tidies watchChat:(BOOL)watchChat firstTime:(BOOL)firstTime mapSeen:(BOOL)mapSeen currency:(NSString *)currency hosts:(NSArray<FonebrewCoreUiHost *> *)hosts identityName:(NSString *)identityName identityEmail:(NSString *)identityEmail logins:(NSArray<FonebrewCoreUiRow *> *)logins copying:(NSString * _Nullable)copying busy:(BOOL)busy me:(FonebrewCoreUiMe *)me __attribute__((swift_name("init(look:accent:sounds:costs:confidence:notices:tidies:watchChat:firstTime:mapSeen:currency:hosts:identityName:identityEmail:logins:copying:busy:me:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *accent __attribute__((swift_name("accent")));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) BOOL confidence __attribute__((swift_name("confidence")));
@property (readonly) NSString * _Nullable copying __attribute__((swift_name("copying")));
@property (readonly) BOOL costs __attribute__((swift_name("costs")));
@property (readonly) NSString *currency __attribute__((swift_name("currency")));
@property (readonly) BOOL firstTime __attribute__((swift_name("firstTime")));
@property (readonly) NSArray<FonebrewCoreUiHost *> *hosts __attribute__((swift_name("hosts")));
@property (readonly) NSString *identityEmail __attribute__((swift_name("identityEmail")));
@property (readonly) NSString *identityName __attribute__((swift_name("identityName")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *logins __attribute__((swift_name("logins")));
@property (readonly) NSString *look __attribute__((swift_name("look")));
@property (readonly) BOOL mapSeen __attribute__((swift_name("mapSeen")));
@property (readonly) FonebrewCoreUiMe *me __attribute__((swift_name("me")));
@property (readonly) BOOL notices __attribute__((swift_name("notices")));
@property (readonly) BOOL sounds __attribute__((swift_name("sounds")));
@property (readonly) BOOL tidies __attribute__((swift_name("tidies")));
@property (readonly) BOOL watchChat __attribute__((swift_name("watchChat")));
@end


/** Ed25519 from CryptoKit, which only Swift can call. */
__attribute__((swift_name("SignHost")))
@protocol FonebrewCoreSignHost
@required
- (BOOL)holdsPublicKey:(NSData *)publicKey message:(NSData *)message signature:(NSData *)signature __attribute__((swift_name("holds(publicKey:message:signature:)")));
- (NSData *)publicKeySeed:(NSData *)seed __attribute__((swift_name("publicKey(seed:)")));
- (NSData *)signSeed:(NSData *)seed message:(NSData *)message __attribute__((swift_name("sign(seed:message:)")));
@end


/** Talking with the open chat. The turns land in it like any others. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TalkRoom")))
@interface FonebrewCoreTalkRoom : FonebrewCoreBase
- (void)begin __attribute__((swift_name("begin()")));
- (void)end __attribute__((swift_name("end()")));
- (void)leave __attribute__((swift_name("leave()")));
- (void)muteOn:(BOOL)on __attribute__((swift_name("mute(on:)")));
- (void)tap __attribute__((swift_name("tap()")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreTalkState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TalkState")))
@interface FonebrewCoreTalkState : FonebrewCoreBase
- (instancetype)initWithPhase:(NSString *)phase line:(NSString *)line words:(NSString *)words muted:(BOOL)muted model:(NSString *)model cloud:(BOOL)cloud problem:(NSString * _Nullable)problem __attribute__((swift_name("init(phase:line:words:muted:model:cloud:problem:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) NSString *model __attribute__((swift_name("model")));
@property (readonly) BOOL muted __attribute__((swift_name("muted")));
@property (readonly) NSString *phase __attribute__((swift_name("phase")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSString *words __attribute__((swift_name("words")));
@end


/** Hands the shared app this iPhone's own parts. Called once, before [Fonebrew] is made. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("ThisPhone")))
@interface FonebrewCoreThisPhone : FonebrewCoreBase
+ (instancetype)alloc __attribute__((unavailable));

/** Hands the shared app this iPhone's own parts. Called once, before [Fonebrew] is made. */
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
+ (instancetype)thisPhone __attribute__((swift_name("init()")));
@property (class, readonly, getter=shared) FonebrewCoreThisPhone *shared __attribute__((swift_name("shared")));

/** Asks once whether Fonebrew may say that something finished. [then] hears yes or no. */
- (void)askToTellThen:(void (^)(FonebrewCoreBoolean *))then __attribute__((swift_name("askToTell(then:)")));

/** Says that iOS may wake [f] for quiet work, and passes on what finished while nobody looked. Called while the app starts up. */
- (void)attachF:(FonebrewCoreFonebrew *)f __attribute__((swift_name("attach(f:)")));
- (void)setUpLlama:(id<FonebrewCoreLlamaHost> _Nullable)llama sign:(id<FonebrewCoreSignHost> _Nullable)sign __attribute__((swift_name("setUp(llama:sign:)")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TodoRoom")))
@interface FonebrewCoreTodoRoom : FonebrewCoreBase
- (void)addTitle:(NSString *)title __attribute__((swift_name("add(title:)")));
- (void)deleteId:(NSString *)id __attribute__((swift_name("delete(id:)")));

/** [days] from today, or a negative number for no date. */
- (void)dueId:(NSString *)id days:(int32_t)days __attribute__((swift_name("due(id:days:)")));
- (void)moveId:(NSString *)id toIndex:(int32_t)toIndex __attribute__((swift_name("move(id:toIndex:)")));
- (void)renameId:(NSString *)id title:(NSString *)title __attribute__((swift_name("rename(id:title:)")));
- (void)toggleId:(NSString *)id __attribute__((swift_name("toggle(id:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreTodoState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TodoState")))
@interface FonebrewCoreTodoState : FonebrewCoreBase
- (instancetype)initWithOpen:(NSArray<FonebrewCoreUiTask *> *)open done:(NSArray<FonebrewCoreUiTask *> *)done __attribute__((swift_name("init(open:done:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiTask *> *done __attribute__((swift_name("done")));
@property (readonly) NSArray<FonebrewCoreUiTask *> *open __attribute__((swift_name("open")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TreeRoom")))
@interface FonebrewCoreTreeRoom : FonebrewCoreBase
- (void)backUp __attribute__((swift_name("backUp()")));
- (void)compareId:(NSString *)id __attribute__((swift_name("compare(id:)")));
- (void)endCompare __attribute__((swift_name("endCompare()")));

/** The chat as plain text, for another assistant or a person. */
- (NSString *)handOff __attribute__((swift_name("handOff()")));
- (void)openId:(NSString *)id __attribute__((swift_name("open(id:)")));
- (void)openChatRootId:(NSString *)rootId __attribute__((swift_name("openChat(rootId:)")));
- (void)sumUpLeafId:(NSString *)leafId __attribute__((swift_name("sumUp(leafId:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreTreeState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("TreeState")))
@interface FonebrewCoreTreeState : FonebrewCoreBase
- (instancetype)initWithRows:(NSArray<FonebrewCoreUiTreeRow *> *)rows family:(NSArray<FonebrewCoreUiFamily *> *)family note:(NSString * _Nullable)note canBackUp:(BOOL)canBackUp busy:(BOOL)busy compare:(NSArray<FonebrewCoreUiWay *> *)compare __attribute__((swift_name("init(rows:family:note:canBackUp:busy:compare:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) BOOL canBackUp __attribute__((swift_name("canBackUp")));
@property (readonly) NSArray<FonebrewCoreUiWay *> *compare __attribute__((swift_name("compare")));
@property (readonly) NSArray<FonebrewCoreUiFamily *> *family __attribute__((swift_name("family")));
@property (readonly) NSString * _Nullable note __attribute__((swift_name("note")));
@property (readonly) NSArray<FonebrewCoreUiTreeRow *> *rows __attribute__((swift_name("rows")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiAnswer")))
@interface FonebrewCoreUiAnswer : FonebrewCoreBase
- (instancetype)initWithBlocks:(NSArray<FonebrewCoreUiBlock *> *)blocks busy:(BOOL)busy problem:(NSString * _Nullable)problem sources:(NSArray<FonebrewCoreUiHit *> *)sources __attribute__((swift_name("init(blocks:busy:problem:sources:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiBlock *> *blocks __attribute__((swift_name("blocks")));
@property (readonly) BOOL busy __attribute__((swift_name("busy")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSArray<FonebrewCoreUiHit *> *sources __attribute__((swift_name("sources")));
@end


/** One piece of a reply, ready to lay out. [text] keeps its inline Markdown (bold, links, code), which iOS draws itself. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiBlock")))
@interface FonebrewCoreUiBlock : FonebrewCoreBase
- (instancetype)initWithId:(int32_t)id kind:(FonebrewCoreUiBlockKind *)kind text:(NSString *)text level:(int32_t)level language:(NSString *)language marker:(NSString *)marker cells:(NSArray<NSArray<NSString *> *> *)cells lines:(NSArray<FonebrewCoreUiDiffLine *> *)lines __attribute__((swift_name("init(id:kind:text:level:language:marker:cells:lines:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<NSArray<NSString *> *> *cells __attribute__((swift_name("cells")));
@property (readonly) int32_t id __attribute__((swift_name("id")));
@property (readonly) FonebrewCoreUiBlockKind *kind __attribute__((swift_name("kind")));
@property (readonly) NSString *language __attribute__((swift_name("language")));
@property (readonly) int32_t level __attribute__((swift_name("level")));
@property (readonly) NSArray<FonebrewCoreUiDiffLine *> *lines __attribute__((swift_name("lines")));
@property (readonly) NSString *marker __attribute__((swift_name("marker")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@end

__attribute__((swift_name("KotlinComparable")))
@protocol FonebrewCoreKotlinComparable
@required
- (int32_t)compareToOther:(id _Nullable)other __attribute__((swift_name("compareTo(other:)")));
@end

__attribute__((swift_name("KotlinEnum")))
@interface FonebrewCoreKotlinEnum<E> : FonebrewCoreBase <FonebrewCoreKotlinComparable>
- (instancetype)initWithName:(NSString *)name ordinal:(int32_t)ordinal __attribute__((swift_name("init(name:ordinal:)"))) __attribute__((objc_designated_initializer));
@property (class, readonly, getter=companion) FonebrewCoreKotlinEnumCompanion *companion __attribute__((swift_name("companion")));
- (int32_t)compareToOther:(E)other __attribute__((swift_name("compareTo(other:)")));
- (BOOL)isEqual:(id _Nullable)other __attribute__((swift_name("isEqual(_:)")));
- (NSUInteger)hash __attribute__((swift_name("hash()")));
- (NSString *)description __attribute__((swift_name("description()")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) int32_t ordinal __attribute__((swift_name("ordinal")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiBlock.Kind")))
@interface FonebrewCoreUiBlockKind : FonebrewCoreKotlinEnum<FonebrewCoreUiBlockKind *>
+ (instancetype)alloc __attribute__((unavailable));
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
- (instancetype)initWithName:(NSString *)name ordinal:(int32_t)ordinal __attribute__((swift_name("init(name:ordinal:)"))) __attribute__((objc_designated_initializer)) __attribute__((unavailable));
@property (class, readonly) FonebrewCoreUiBlockKind *paragraph __attribute__((swift_name("paragraph")));
@property (class, readonly) FonebrewCoreUiBlockKind *heading __attribute__((swift_name("heading")));
@property (class, readonly) FonebrewCoreUiBlockKind *bullet __attribute__((swift_name("bullet")));
@property (class, readonly) FonebrewCoreUiBlockKind *quote __attribute__((swift_name("quote")));
@property (class, readonly) FonebrewCoreUiBlockKind *code __attribute__((swift_name("code")));
@property (class, readonly) FonebrewCoreUiBlockKind *diff __attribute__((swift_name("diff")));
@property (class, readonly) FonebrewCoreUiBlockKind *table __attribute__((swift_name("table")));
@property (class, readonly) FonebrewCoreUiBlockKind *rule __attribute__((swift_name("rule")));
+ (FonebrewCoreKotlinArray<FonebrewCoreUiBlockKind *> *)values __attribute__((swift_name("values()")));
@property (class, readonly) NSArray<FonebrewCoreUiBlockKind *> *entries __attribute__((swift_name("entries")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiChange")))
@interface FonebrewCoreUiChange : FonebrewCoreBase
- (instancetype)initWithPath:(NSString *)path word:(NSString *)word staged:(BOOL)staged __attribute__((swift_name("init(path:word:staged:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) BOOL staged __attribute__((swift_name("staged")));
@property (readonly) NSString *word __attribute__((swift_name("word")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiChat")))
@interface FonebrewCoreUiChat : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title detail:(NSString *)detail starred:(BOOL)starred archived:(BOOL)archived open:(BOOL)open branches:(int32_t)branches project:(NSString * _Nullable)project from:(NSString * _Nullable)from __attribute__((swift_name("init(id:title:detail:starred:archived:open:branches:project:from:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL archived __attribute__((swift_name("archived")));
@property (readonly) int32_t branches __attribute__((swift_name("branches")));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString * _Nullable from __attribute__((swift_name("from")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) BOOL open __attribute__((swift_name("open")));
@property (readonly) NSString * _Nullable project __attribute__((swift_name("project")));
@property (readonly) BOOL starred __attribute__((swift_name("starred")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiChatGroup")))
@interface FonebrewCoreUiChatGroup : FonebrewCoreBase
- (instancetype)initWithName:(NSString *)name chats:(NSArray<FonebrewCoreUiChat *> *)chats __attribute__((swift_name("init(name:chats:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiChat *> *chats __attribute__((swift_name("chats")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiCheck")))
@interface FonebrewCoreUiCheck : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title detail:(NSString *)detail status:(NSString *)status marked:(NSString * _Nullable)marked __attribute__((swift_name("init(id:title:detail:status:marked:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString * _Nullable marked __attribute__((swift_name("marked")));
@property (readonly) NSString *status __attribute__((swift_name("status")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiCiRun")))
@interface FonebrewCoreUiCiRun : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title detail:(NSString *)detail state:(NSString *)state address:(NSString *)address __attribute__((swift_name("init(id:title:detail:state:address:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *address __attribute__((swift_name("address")));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *state __attribute__((swift_name("state")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiClash")))
@interface FonebrewCoreUiClash : FonebrewCoreBase
- (instancetype)initWithPath:(NSString *)path regions:(int32_t)regions __attribute__((swift_name("init(path:regions:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) int32_t regions __attribute__((swift_name("regions")));
@end


/** Asked before a message goes to a cloud model this phone suggests. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiCloudQuestion")))
@interface FonebrewCoreUiCloudQuestion : FonebrewCoreBase
- (instancetype)initWithTo:(NSString *)to line:(NSString *)line here:(NSString * _Nullable)here __attribute__((swift_name("init(to:line:here:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable here __attribute__((swift_name("here")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) NSString *to __attribute__((swift_name("to")));
@end


/** [sign] is "+", "-" or " ": what a line of a change is, in a character as well as a colour. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiDiffLine")))
@interface FonebrewCoreUiDiffLine : FonebrewCoreBase
- (instancetype)initWithSign:(NSString *)sign text:(NSString *)text __attribute__((swift_name("init(sign:text:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *sign __attribute__((swift_name("sign")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiDownload")))
@interface FonebrewCoreUiDownload : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name fraction:(double)fraction line:(NSString *)line running:(BOOL)running failed:(BOOL)failed __attribute__((swift_name("init(id:name:fraction:line:running:failed:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL failed __attribute__((swift_name("failed")));
@property (readonly) double fraction __attribute__((swift_name("fraction")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL running __attribute__((swift_name("running")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiFamily")))
@interface FonebrewCoreUiFamily : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title detail:(NSString *)detail depth:(int32_t)depth __attribute__((swift_name("init(id:title:detail:depth:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t depth __attribute__((swift_name("depth")));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiFile")))
@interface FonebrewCoreUiFile : FonebrewCoreBase
- (instancetype)initWithPath:(NSString *)path name:(NSString *)name folder:(BOOL)folder size:(NSString *)size __attribute__((swift_name("init(path:name:folder:size:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL folder __attribute__((swift_name("folder")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) NSString *size __attribute__((swift_name("size")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiFileDiff")))
@interface FonebrewCoreUiFileDiff : FonebrewCoreBase
- (instancetype)initWithPath:(NSString *)path word:(NSString *)word added:(int32_t)added removed:(int32_t)removed lines:(NSArray<FonebrewCoreUiDiffLine *> *)lines kept:(BOOL)kept __attribute__((swift_name("init(path:word:added:removed:lines:kept:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t added __attribute__((swift_name("added")));
@property (readonly) BOOL kept __attribute__((swift_name("kept")));
@property (readonly) NSArray<FonebrewCoreUiDiffLine *> *lines __attribute__((swift_name("lines")));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) int32_t removed __attribute__((swift_name("removed")));
@property (readonly) NSString *word __attribute__((swift_name("word")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiFree")))
@interface FonebrewCoreUiFree : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name line:(NSString *)line address:(NSString *)address place:(int32_t)place mine:(BOOL)mine __attribute__((swift_name("init(id:name:line:address:place:mine:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *address __attribute__((swift_name("address")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) BOOL mine __attribute__((swift_name("mine")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) int32_t place __attribute__((swift_name("place")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiHit")))
@interface FonebrewCoreUiHit : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title snippet:(NSString *)snippet detail:(NSString *)detail kind:(NSString *)kind __attribute__((swift_name("init(id:title:snippet:detail:kind:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *kind __attribute__((swift_name("kind")));
@property (readonly) NSString *snippet __attribute__((swift_name("snippet")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiHost")))
@interface FonebrewCoreUiHost : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name detail:(NSString *)detail ready:(BOOL)ready hasBuilds:(BOOL)hasBuilds status:(NSString * _Nullable)status every:(NSString *)every byItself:(NSString * _Nullable)byItself __attribute__((swift_name("init(id:name:detail:ready:hasBuilds:status:every:byItself:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable byItself __attribute__((swift_name("byItself")));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *every __attribute__((swift_name("every")));
@property (readonly) BOOL hasBuilds __attribute__((swift_name("hasBuilds")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL ready __attribute__((swift_name("ready")));
@property (readonly) NSString * _Nullable status __attribute__((swift_name("status")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiImport")))
@interface FonebrewCoreUiImport : FonebrewCoreBase
- (instancetype)initWithName:(NSString *)name signedBy:(NSString *)signedBy reaches:(NSArray<NSString *> *)reaches steps:(NSArray<NSString *> *)steps problem:(NSString * _Nullable)problem __attribute__((swift_name("init(name:signedBy:reaches:steps:problem:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSArray<NSString *> *reaches __attribute__((swift_name("reaches")));
@property (readonly) NSString *signedBy __attribute__((swift_name("signedBy")));
@property (readonly) NSArray<NSString *> *steps __attribute__((swift_name("steps")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiLocal")))
@interface FonebrewCoreUiLocal : FonebrewCoreBase
- (instancetype)initWithName:(NSString *)name title:(NSString *)title size:(NSString *)size __attribute__((swift_name("init(name:title:size:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *size __attribute__((swift_name("size")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiLoop")))
@interface FonebrewCoreUiLoop : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name detail:(NSString *)detail running:(BOOL)running timing:(NSString * _Nullable)timing __attribute__((swift_name("init(id:name:detail:running:timing:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL running __attribute__((swift_name("running")));
@property (readonly) NSString * _Nullable timing __attribute__((swift_name("timing")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiMe")))
@interface FonebrewCoreUiMe : FonebrewCoreBase
- (instancetype)initWithNone:(BOOL)none stayed:(double)stayed stayedLine:(NSString *)stayedLine facts:(NSArray<FonebrewCoreUiRow *> *)facts models:(NSArray<FonebrewCoreUiRow *> *)models connected:(NSArray<FonebrewCoreUiRow *> *)connected __attribute__((swift_name("init(none:stayed:stayedLine:facts:models:connected:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiRow *> *connected __attribute__((swift_name("connected")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *facts __attribute__((swift_name("facts")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *models __attribute__((swift_name("models")));
@property (readonly) BOOL none __attribute__((swift_name("none")));
@property (readonly) double stayed __attribute__((swift_name("stayed")));
@property (readonly) NSString *stayedLine __attribute__((swift_name("stayedLine")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiMention")))
@interface FonebrewCoreUiMention : FonebrewCoreBase
- (instancetype)initWithName:(NSString *)name __attribute__((swift_name("init(name:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@end


/** The two places a model can be. Screens show both as a shape and a word, never as a colour alone. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiModel")))
@interface FonebrewCoreUiModel : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name cloud:(BOOL)cloud chosen:(BOOL)chosen runnable:(BOOL)runnable detail:(NSString * _Nullable)detail __attribute__((swift_name("init(id:name:cloud:chosen:runnable:detail:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL chosen __attribute__((swift_name("chosen")));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString * _Nullable detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL runnable __attribute__((swift_name("runnable")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiOpenFile")))
@interface FonebrewCoreUiOpenFile : FonebrewCoreBase
- (instancetype)initWithPath:(NSString *)path text:(NSString *)text readOnly:(BOOL)readOnly note:(NSString * _Nullable)note recovered:(BOOL)recovered refused:(NSString * _Nullable)refused __attribute__((swift_name("init(path:text:readOnly:note:recovered:refused:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable note __attribute__((swift_name("note")));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) BOOL readOnly __attribute__((swift_name("readOnly")));
@property (readonly) BOOL recovered __attribute__((swift_name("recovered")));
@property (readonly) NSString * _Nullable refused __attribute__((swift_name("refused")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiPainted")))
@interface FonebrewCoreUiPainted : FonebrewCoreBase
- (instancetype)initWithStart:(int32_t)start end:(int32_t)end kind:(NSString *)kind __attribute__((swift_name("init(start:end:kind:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t end __attribute__((swift_name("end")));
@property (readonly) NSString *kind __attribute__((swift_name("kind")));
@property (readonly) int32_t start __attribute__((swift_name("start")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiPicture")))
@interface FonebrewCoreUiPicture : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id path:(NSString *)path detail:(NSString *)detail starred:(BOOL)starred __attribute__((swift_name("init(id:path:detail:starred:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *path __attribute__((swift_name("path")));
@property (readonly) BOOL starred __attribute__((swift_name("starred")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiPlace")))
@interface FonebrewCoreUiPlace : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id document:(NSString *)document label:(NSString *)label documentId:(NSString *)documentId section:(int32_t)section __attribute__((swift_name("init(id:document:label:documentId:section:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *document __attribute__((swift_name("document")));
@property (readonly) NSString *documentId __attribute__((swift_name("documentId")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *label __attribute__((swift_name("label")));
@property (readonly) int32_t section __attribute__((swift_name("section")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiPrivateTurn")))
@interface FonebrewCoreUiPrivateTurn : FonebrewCoreBase
- (instancetype)initWithId:(int32_t)id mine:(BOOL)mine text:(NSString *)text blocks:(NSArray<FonebrewCoreUiBlock *> *)blocks stopped:(BOOL)stopped live:(BOOL)live __attribute__((swift_name("init(id:mine:text:blocks:stopped:live:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiBlock *> *blocks __attribute__((swift_name("blocks")));
@property (readonly) int32_t id __attribute__((swift_name("id")));
@property (readonly) BOOL live __attribute__((swift_name("live")));
@property (readonly) BOOL mine __attribute__((swift_name("mine")));
@property (readonly) BOOL stopped __attribute__((swift_name("stopped")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiProposal")))
@interface FonebrewCoreUiProposal : FonebrewCoreBase
- (instancetype)initWithId:(int32_t)id name:(NSString *)name goal:(NSString * _Nullable)goal detail:(NSString *)detail picked:(BOOL)picked __attribute__((swift_name("init(id:name:goal:detail:picked:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString * _Nullable goal __attribute__((swift_name("goal")));
@property (readonly) int32_t id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL picked __attribute__((swift_name("picked")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiProvider")))
@interface FonebrewCoreUiProvider : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name model:(NSString *)model hasKey:(BOOL)hasKey kind:(NSString *)kind address:(NSString *)address sees:(BOOL)sees window:(int32_t)window known:(NSString *)known monthly:(NSString *)monthly __attribute__((swift_name("init(id:name:model:hasKey:kind:address:sees:window:known:monthly:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *address __attribute__((swift_name("address")));
@property (readonly) BOOL hasKey __attribute__((swift_name("hasKey")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *kind __attribute__((swift_name("kind")));
@property (readonly) NSString *known __attribute__((swift_name("known")));
@property (readonly) NSString *model __attribute__((swift_name("model")));
@property (readonly) NSString *monthly __attribute__((swift_name("monthly")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL sees __attribute__((swift_name("sees")));
@property (readonly) int32_t window __attribute__((swift_name("window")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRecord")))
@interface FonebrewCoreUiRecord : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title facts:(NSArray<FonebrewCoreUiRow *> *)facts lines:(NSArray<FonebrewCoreUiRecordLine *> *)lines problem:(NSString * _Nullable)problem hasWords:(BOOL)hasWords __attribute__((swift_name("init(id:title:facts:lines:problem:hasWords:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiRow *> *facts __attribute__((swift_name("facts")));
@property (readonly) BOOL hasWords __attribute__((swift_name("hasWords")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSArray<FonebrewCoreUiRecordLine *> *lines __attribute__((swift_name("lines")));
@property (readonly) NSString * _Nullable problem __attribute__((swift_name("problem")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRecordLine")))
@interface FonebrewCoreUiRecordLine : FonebrewCoreBase
- (instancetype)initWithId:(int32_t)id title:(NSString *)title detail:(NSString * _Nullable)detail more:(NSString * _Nullable)more place:(NSString *)place __attribute__((swift_name("init(id:title:detail:more:place:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable detail __attribute__((swift_name("detail")));
@property (readonly) int32_t id __attribute__((swift_name("id")));
@property (readonly) NSString * _Nullable more __attribute__((swift_name("more")));
@property (readonly) NSString *place __attribute__((swift_name("place")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end


/** A line with something to tap, as most lists in the app are made of. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRow")))
@interface FonebrewCoreUiRow : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title detail:(NSString * _Nullable)detail mark:(NSString *)mark on:(BOOL)on enabled:(BOOL)enabled __attribute__((swift_name("init(id:title:detail:mark:on:enabled:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable detail __attribute__((swift_name("detail")));
@property (readonly) BOOL enabled __attribute__((swift_name("enabled")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *mark __attribute__((swift_name("mark")));
@property (readonly) BOOL on __attribute__((swift_name("on")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end


/** The loop at work, or the last one that was. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRun")))
@interface FonebrewCoreUiRun : FonebrewCoreBase
- (instancetype)initWithLoopId:(NSString * _Nullable)loopId name:(NSString *)name running:(BOOL)running header:(NSString *)header steps:(NSArray<FonebrewCoreUiRunStep *> *)steps question:(FonebrewCoreUiRunQuestion * _Nullable)question ended:(NSString * _Nullable)ended summary:(NSArray<NSString *> *)summary error:(NSString * _Nullable)error note:(NSString * _Nullable)note answer:(NSArray<FonebrewCoreUiBlock *> *)answer used:(FonebrewCoreDouble * _Nullable)used __attribute__((swift_name("init(loopId:name:running:header:steps:question:ended:summary:error:note:answer:used:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiBlock *> *answer __attribute__((swift_name("answer")));
@property (readonly) NSString * _Nullable ended __attribute__((swift_name("ended")));
@property (readonly) NSString * _Nullable error __attribute__((swift_name("error")));
@property (readonly) NSString *header __attribute__((swift_name("header")));
@property (readonly) NSString * _Nullable loopId __attribute__((swift_name("loopId")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString * _Nullable note __attribute__((swift_name("note")));
@property (readonly) FonebrewCoreUiRunQuestion * _Nullable question __attribute__((swift_name("question")));
@property (readonly) BOOL running __attribute__((swift_name("running")));
@property (readonly) NSArray<FonebrewCoreUiRunStep *> *steps __attribute__((swift_name("steps")));
@property (readonly) NSArray<NSString *> *summary __attribute__((swift_name("summary")));
@property (readonly) FonebrewCoreDouble * _Nullable used __attribute__((swift_name("used")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRunQuestion")))
@interface FonebrewCoreUiRunQuestion : FonebrewCoreBase
- (instancetype)initWithTitle:(NSString *)title detail:(NSString *)detail yes:(NSString *)yes no:(NSString *)no whole:(NSString * _Nullable)whole __attribute__((swift_name("init(title:detail:yes:no:whole:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *no __attribute__((swift_name("no")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@property (readonly) NSString * _Nullable whole __attribute__((swift_name("whole")));
@property (readonly) NSString *yes __attribute__((swift_name("yes")));
@end


/** What has to be filled in and agreed before a loop starts. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRunSheet")))
@interface FonebrewCoreUiRunSheet : FonebrewCoreBase
- (instancetype)initWithLoopId:(NSString *)loopId name:(NSString *)name blanks:(NSArray<FonebrewCoreUiRow *> *)blanks headline:(NSString *)headline tools:(NSArray<NSString *> *)tools hosts:(NSArray<NSString *> *)hosts warnings:(NSArray<NSString *> *)warnings needsYes:(BOOL)needsYes blocked:(BOOL)blocked cloud:(NSString * _Nullable)cloud limit:(NSString *)limit noLimit:(BOOL)noLimit currency:(NSString *)currency priced:(BOOL)priced judge:(BOOL)judge __attribute__((swift_name("init(loopId:name:blanks:headline:tools:hosts:warnings:needsYes:blocked:cloud:limit:noLimit:currency:priced:judge:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiRow *> *blanks __attribute__((swift_name("blanks")));
@property (readonly) BOOL blocked __attribute__((swift_name("blocked")));
@property (readonly) NSString * _Nullable cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString *currency __attribute__((swift_name("currency")));
@property (readonly) NSString *headline __attribute__((swift_name("headline")));
@property (readonly) NSArray<NSString *> *hosts __attribute__((swift_name("hosts")));
@property (readonly) BOOL judge __attribute__((swift_name("judge")));
@property (readonly) NSString *limit __attribute__((swift_name("limit")));
@property (readonly) NSString *loopId __attribute__((swift_name("loopId")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL needsYes __attribute__((swift_name("needsYes")));
@property (readonly) BOOL noLimit __attribute__((swift_name("noLimit")));
@property (readonly) BOOL priced __attribute__((swift_name("priced")));
@property (readonly) NSArray<NSString *> *tools __attribute__((swift_name("tools")));
@property (readonly) NSArray<NSString *> *warnings __attribute__((swift_name("warnings")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiRunStep")))
@interface FonebrewCoreUiRunStep : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name state:(NSString *)state facts:(NSString *)facts text:(NSString *)text depth:(int32_t)depth __attribute__((swift_name("init(id:name:state:facts:text:depth:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t depth __attribute__((swift_name("depth")));
@property (readonly) NSString *facts __attribute__((swift_name("facts")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *state __attribute__((swift_name("state")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiSeat")))
@interface FonebrewCoreUiSeat : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name cloud:(BOOL)cloud takesPart:(BOOL)takesPart goodAt:(NSString *)goodAt __attribute__((swift_name("init(id:name:cloud:takesPart:goodAt:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString *goodAt __attribute__((swift_name("goodAt")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL takesPart __attribute__((swift_name("takesPart")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiShelfModel")))
@interface FonebrewCoreUiShelfModel : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name facts:(NSString *)facts fit:(NSString *)fit fits:(BOOL)fits here:(BOOL)here download:(FonebrewCoreUiDownload * _Nullable)download __attribute__((swift_name("init(id:name:facts:fit:fits:here:download:)"))) __attribute__((objc_designated_initializer));
@property (readonly) FonebrewCoreUiDownload * _Nullable download __attribute__((swift_name("download")));
@property (readonly) NSString *facts __attribute__((swift_name("facts")));
@property (readonly) NSString *fit __attribute__((swift_name("fit")));
@property (readonly) BOOL fits __attribute__((swift_name("fits")));
@property (readonly) BOOL here __attribute__((swift_name("here")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiSize")))
@interface FonebrewCoreUiSize : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id letter:(NSString *)letter spoken:(NSString *)spoken name:(NSString *)name facts:(NSString *)facts fits:(BOOL)fits chosen:(BOOL)chosen __attribute__((swift_name("init(id:letter:spoken:name:facts:fits:chosen:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL chosen __attribute__((swift_name("chosen")));
@property (readonly) NSString *facts __attribute__((swift_name("facts")));
@property (readonly) BOOL fits __attribute__((swift_name("fits")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *letter __attribute__((swift_name("letter")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *spoken __attribute__((swift_name("spoken")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiSource")))
@interface FonebrewCoreUiSource : FonebrewCoreBase
- (instancetype)initWithTitle:(NSString *)title address:(NSString *)address __attribute__((swift_name("init(title:address:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *address __attribute__((swift_name("address")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end


/** One step on the page where a loop is changed. [kind] is "start", "end", "step", "choice" or "tool". */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiStep")))
@interface FonebrewCoreUiStep : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id kind:(NSString *)kind name:(NSString *)name told:(NSString *)told modelId:(NSString * _Nullable)modelId model:(NSString *)model ways:(NSArray<FonebrewCoreUiWayOut *> *)ways __attribute__((swift_name("init(id:kind:name:told:modelId:model:ways:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *kind __attribute__((swift_name("kind")));
@property (readonly) NSString *model __attribute__((swift_name("model")));
@property (readonly) NSString * _Nullable modelId __attribute__((swift_name("modelId")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) NSString *told __attribute__((swift_name("told")));
@property (readonly) NSArray<FonebrewCoreUiWayOut *> *ways __attribute__((swift_name("ways")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTask")))
@interface FonebrewCoreUiTask : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title done:(BOOL)done due:(NSString * _Nullable)due late:(BOOL)late fromChat:(BOOL)fromChat __attribute__((swift_name("init(id:title:done:due:late:fromChat:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL done __attribute__((swift_name("done")));
@property (readonly) NSString * _Nullable due __attribute__((swift_name("due")));
@property (readonly) BOOL fromChat __attribute__((swift_name("fromChat")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) BOOL late __attribute__((swift_name("late")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end


/** A name, project or tags this phone's own model suggests for a chat. Nothing changes until it is taken. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTidy")))
@interface FonebrewCoreUiTidy : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title suggestion:(NSString *)suggestion __attribute__((swift_name("init(id:title:suggestion:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *suggestion __attribute__((swift_name("suggestion")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTiming")))
@interface FonebrewCoreUiTiming : FonebrewCoreBase
- (instancetype)initWithEvery:(NSString *)every day:(int32_t)day time:(NSString *)time limit:(NSString *)limit on:(BOOL)on line:(NSString *)line state:(NSString *)state __attribute__((swift_name("init(every:day:time:limit:on:line:state:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t day __attribute__((swift_name("day")));
@property (readonly) NSString *every __attribute__((swift_name("every")));
@property (readonly) NSString *limit __attribute__((swift_name("limit")));
@property (readonly) NSString *line __attribute__((swift_name("line")));
@property (readonly) BOOL on __attribute__((swift_name("on")));
@property (readonly) NSString *state __attribute__((swift_name("state")));
@property (readonly) NSString *time __attribute__((swift_name("time")));
@end


/** One message in the chat's tree. [forks] is how many forks stand above it, which is how far it is set in. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTreeRow")))
@interface FonebrewCoreUiTreeRow : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id who:(NSString *)who text:(NSString *)text forks:(int32_t)forks here:(BOOL)here branches:(int32_t)branches last:(BOOL)last __attribute__((swift_name("init(id:who:text:forks:here:branches:last:)"))) __attribute__((objc_designated_initializer));
@property (readonly) int32_t branches __attribute__((swift_name("branches")));
@property (readonly) int32_t forks __attribute__((swift_name("forks")));
@property (readonly) BOOL here __attribute__((swift_name("here")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) BOOL last __attribute__((swift_name("last")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@property (readonly) NSString *who __attribute__((swift_name("who")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTrial")))
@interface FonebrewCoreUiTrial : FonebrewCoreBase
- (instancetype)initWithWorst:(NSString *)worst steps:(NSArray<FonebrewCoreUiRow *> *)steps ended:(NSString * _Nullable)ended __attribute__((swift_name("init(worst:steps:ended:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString * _Nullable ended __attribute__((swift_name("ended")));
@property (readonly) NSArray<FonebrewCoreUiRow *> *steps __attribute__((swift_name("steps")));
@property (readonly) NSString *worst __attribute__((swift_name("worst")));
@end


/** One message on screen. [places] says where in a document an answer came from; [note] is a line under it, such as "Stopped". */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiTurn")))
@interface FonebrewCoreUiTurn : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id mine:(BOOL)mine text:(NSString *)text blocks:(NSArray<FonebrewCoreUiBlock *> *)blocks model:(NSString * _Nullable)model cloud:(BOOL)cloud ways:(int32_t)ways way:(int32_t)way pictures:(NSArray<NSString *> *)pictures places:(NSArray<FonebrewCoreUiPlace *> *)places note:(NSString * _Nullable)note cost:(NSString * _Nullable)cost starred:(BOOL)starred liked:(int32_t)liked live:(BOOL)live __attribute__((swift_name("init(id:mine:text:blocks:model:cloud:ways:way:pictures:places:note:cost:starred:liked:live:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiBlock *> *blocks __attribute__((swift_name("blocks")));
@property (readonly) BOOL cloud __attribute__((swift_name("cloud")));
@property (readonly) NSString * _Nullable cost __attribute__((swift_name("cost")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) int32_t liked __attribute__((swift_name("liked")));
@property (readonly) BOOL live __attribute__((swift_name("live")));
@property (readonly) BOOL mine __attribute__((swift_name("mine")));
@property (readonly) NSString * _Nullable model __attribute__((swift_name("model")));
@property (readonly) NSString * _Nullable note __attribute__((swift_name("note")));
@property (readonly) NSArray<NSString *> *pictures __attribute__((swift_name("pictures")));
@property (readonly) NSArray<FonebrewCoreUiPlace *> *places __attribute__((swift_name("places")));
@property (readonly) BOOL starred __attribute__((swift_name("starred")));
@property (readonly) NSString *text __attribute__((swift_name("text")));
@property (readonly) int32_t way __attribute__((swift_name("way")));

/** How many ways the chat went from the message before this one, and which of them this is, from 1. */
@property (readonly) int32_t ways __attribute__((swift_name("ways")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiUse")))
@interface FonebrewCoreUiUse : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id title:(NSString *)title whenText:(NSString *)whenText to:(NSString *)to carries:(NSString *)carries heading:(NSString *)heading __attribute__((swift_name("init(id:title:whenText:to:carries:heading:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSString *carries __attribute__((swift_name("carries")));
@property (readonly) NSString *heading __attribute__((swift_name("heading")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *title __attribute__((swift_name("title")));
@property (readonly) NSString *to __attribute__((swift_name("to")));
@property (readonly) NSString *whenText __attribute__((swift_name("whenText")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiVoice")))
@interface FonebrewCoreUiVoice : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name how:(NSString *)how remembers:(NSString *)remembers modelId:(NSString * _Nullable)modelId model:(NSString *)model on:(BOOL)on documents:(NSArray<FonebrewCoreUiRow *> *)documents __attribute__((swift_name("init(id:name:how:remembers:modelId:model:on:documents:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiRow *> *documents __attribute__((swift_name("documents")));
@property (readonly) NSString *how __attribute__((swift_name("how")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *model __attribute__((swift_name("model")));
@property (readonly) NSString * _Nullable modelId __attribute__((swift_name("modelId")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@property (readonly) BOOL on __attribute__((swift_name("on")));
@property (readonly) NSString *remembers __attribute__((swift_name("remembers")));
@end


/** One of several voices answering the same message. */
__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiVoiceAnswer")))
@interface FonebrewCoreUiVoiceAnswer : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id name:(NSString *)name blocks:(NSArray<FonebrewCoreUiBlock *> *)blocks done:(BOOL)done canContinue:(BOOL)canContinue __attribute__((swift_name("init(id:name:blocks:done:canContinue:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiBlock *> *blocks __attribute__((swift_name("blocks")));
@property (readonly) BOOL canContinue __attribute__((swift_name("canContinue")));
@property (readonly) BOOL done __attribute__((swift_name("done")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *name __attribute__((swift_name("name")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiWay")))
@interface FonebrewCoreUiWay : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id preview:(NSString *)preview detail:(NSString *)detail active:(BOOL)active __attribute__((swift_name("init(id:preview:detail:active:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL active __attribute__((swift_name("active")));
@property (readonly) NSString *detail __attribute__((swift_name("detail")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *preview __attribute__((swift_name("preview")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("UiWayOut")))
@interface FonebrewCoreUiWayOut : FonebrewCoreBase
- (instancetype)initWithId:(NSString *)id label:(NSString *)label toId:(NSString *)toId toName:(NSString *)toName back:(BOOL)back __attribute__((swift_name("init(id:label:toId:toName:back:)"))) __attribute__((objc_designated_initializer));
@property (readonly) BOOL back __attribute__((swift_name("back")));
@property (readonly) NSString *id __attribute__((swift_name("id")));
@property (readonly) NSString *label __attribute__((swift_name("label")));
@property (readonly) NSString *toId __attribute__((swift_name("toId")));
@property (readonly) NSString *toName __attribute__((swift_name("toName")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("VoicesRoom")))
@interface FonebrewCoreVoicesRoom : FonebrewCoreBase
- (void)removeId:(NSString *)id __attribute__((swift_name("remove(id:)")));

/** An empty [id] makes a new voice. */
- (void)saveId:(NSString *)id name:(NSString *)name how:(NSString *)how remembers:(NSString *)remembers modelId:(NSString * _Nullable)modelId documentIds:(NSArray<NSString *> *)documentIds __attribute__((swift_name("save(id:name:how:remembers:modelId:documentIds:)")));
- (void)turnId:(NSString *)id on:(BOOL)on __attribute__((swift_name("turn(id:on:)")));
@property (readonly) FonebrewCoreFeed<FonebrewCoreVoicesState *> *state __attribute__((swift_name("state")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("VoicesState")))
@interface FonebrewCoreVoicesState : FonebrewCoreBase
- (instancetype)initWithVoices:(NSArray<FonebrewCoreUiVoice *> *)voices models:(NSArray<FonebrewCoreUiModel *> *)models __attribute__((swift_name("init(voices:models:)"))) __attribute__((objc_designated_initializer));
@property (readonly) NSArray<FonebrewCoreUiModel *> *models __attribute__((swift_name("models")));
@property (readonly) NSArray<FonebrewCoreUiVoice *> *voices __attribute__((swift_name("voices")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("Watch")))
@interface FonebrewCoreWatch : FonebrewCoreBase
- (void)stop __attribute__((swift_name("stop()")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("KotlinEnumCompanion")))
@interface FonebrewCoreKotlinEnumCompanion : FonebrewCoreBase
+ (instancetype)alloc __attribute__((unavailable));
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
+ (instancetype)companion __attribute__((swift_name("init()")));
@property (class, readonly, getter=shared) FonebrewCoreKotlinEnumCompanion *shared __attribute__((swift_name("shared")));
@end

__attribute__((objc_subclassing_restricted))
__attribute__((swift_name("KotlinArray")))
@interface FonebrewCoreKotlinArray<T> : FonebrewCoreBase
+ (instancetype)arrayWithSize:(int32_t)size init:(T _Nullable (^)(FonebrewCoreInt *))init __attribute__((swift_name("init(size:init:)")));
+ (instancetype)alloc __attribute__((unavailable));
+ (instancetype)allocWithZone:(struct _NSZone *)zone __attribute__((unavailable));
- (T _Nullable)getIndex:(int32_t)index __attribute__((swift_name("get(index:)")));
- (id<FonebrewCoreKotlinIterator>)iterator __attribute__((swift_name("iterator()")));
- (void)setIndex:(int32_t)index value:(T _Nullable)value __attribute__((swift_name("set(index:value:)")));
@property (readonly) int32_t size __attribute__((swift_name("size")));
@end

__attribute__((swift_name("KotlinIterator")))
@protocol FonebrewCoreKotlinIterator
@required
- (BOOL)hasNext __attribute__((swift_name("hasNext()")));
- (id _Nullable)next __attribute__((swift_name("next()")));
@end

#pragma pop_macro("_Nullable_result")
#pragma clang diagnostic pop
NS_ASSUME_NONNULL_END
