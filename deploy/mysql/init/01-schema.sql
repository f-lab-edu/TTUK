
    create table category (
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        updated_at datetime(6) not null,
        name varchar(30) not null,
        primary key (id)
    ) engine=InnoDB;

    create table group_purchase (
        base_price integer not null,
        discount_step_size integer not null,
        discount_value integer not null,
        final_headcount integer,
        final_price integer,
        floor_price integer not null,
        max_headcount integer,
        settle_fail_count integer not null,
        canceled_at datetime(6),
        category_id bigint not null,
        close_at datetime(6) not null,
        closed_at datetime(6),
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        next_settle_at datetime(6),
        seller_id bigint not null,
        updated_at datetime(6) not null,
        discount_type varchar(20) not null check ((discount_type in ('RATE','AMOUNT'))),
        status varchar(20) not null check ((status in ('OPEN','CLOSED','CANCELED'))),
        unit varchar(20) not null,
        title varchar(50) not null,
        cancel_reason varchar(200),
        description varchar(1000),
        primary key (id),
        constraint ck_group_purchase_final_values check (status = 'OPEN' or (final_headcount is not null and final_price is not null))
    ) engine=InnoDB;

    create table group_purchase_image (
        sort_order integer not null,
        created_at datetime(6) not null,
        group_purchase_id bigint not null,
        id bigint not null auto_increment,
        updated_at datetime(6) not null,
        image_key varchar(255) not null,
        primary key (id)
    ) engine=InnoDB;

    create table member (
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        updated_at datetime(6) not null,
        role varchar(10) not null check ((role in ('BUYER','SELLER'))),
        zip_code varchar(10) not null,
        nickname varchar(15) not null,
        phone_num varchar(20) not null,
        email varchar(100) not null,
        address varchar(255) not null,
        address_detail varchar(255),
        password varchar(255) not null,
        primary key (id)
    ) engine=InnoDB;

    create table member_category (
        category_id bigint not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        member_id bigint not null,
        updated_at datetime(6) not null,
        primary key (id)
    ) engine=InnoDB;

    create table notification (
        is_read tinyint not null check ((is_read in (0,1))),
        created_at datetime(6) not null,
        group_purchase_id bigint,
        id bigint not null auto_increment,
        member_id bigint not null,
        outbox_id bigint not null,
        read_at datetime(6),
        type varchar(30) not null check ((type in ('NEW_GROUP_PURCHASE','GROUP_PURCHASE_CANCELED'))),
        message varchar(300) not null,
        primary key (id)
    ) engine=InnoDB;

    create table notification_outbox (
        retry_count integer not null,
        created_at datetime(6) not null,
        group_purchase_id bigint not null,
        id bigint not null auto_increment,
        next_retry_at datetime(6),
        published_at datetime(6),
        updated_at datetime(6) not null,
        status varchar(20) not null check ((status in ('PENDING','PUBLISHED'))),
        type varchar(30) not null check ((type in ('NEW_GROUP_PURCHASE','GROUP_PURCHASE_CANCELED'))),
        payload json not null,
        primary key (id)
    ) engine=InnoDB;

    create table participation (
        quantity integer not null,
        canceled_at datetime(6),
        created_at datetime(6) not null,
        group_purchase_id bigint not null,
        id bigint not null auto_increment,
        joined_at datetime(6) not null,
        joined_member_id bigint generated always as (case when status = 'JOINED' then member_id end) virtual,
        member_id bigint not null,
        updated_at datetime(6) not null,
        canceled_by varchar(20) check ((canceled_by in ('BUYER','SELLER','SYSTEM'))),
        status varchar(20) not null check ((status in ('JOINED','CANCELED'))),
        primary key (id)
    ) engine=InnoDB;

    alter table category 
       add constraint uk_category_name unique (name);

    create index idx_group_purchase_status_category_close 
       on group_purchase (status, category_id, close_at);

    create index idx_group_purchase_status_close 
       on group_purchase (status, close_at);

    alter table group_purchase_image 
       add constraint uk_group_purchase_image_order unique (group_purchase_id, sort_order);

    alter table member 
       add constraint uk_member_email unique (email);

    create index idx_member_category_category 
       on member_category (category_id);

    alter table member_category 
       add constraint uk_member_category unique (member_id, category_id);

    create index idx_notification_member_id 
       on notification (member_id, id);

    create index idx_notification_member_read 
       on notification (member_id, is_read);

    alter table notification 
       add constraint uk_notification_outbox_member unique (outbox_id, member_id);

    create index idx_notification_outbox_status_id 
       on notification_outbox (status, id);

    create index idx_participation_group_purchase_status_quantity 
       on participation (group_purchase_id, status, quantity);

    alter table participation 
       add constraint uk_participation_joined_member unique (group_purchase_id, joined_member_id);

    alter table group_purchase 
       add constraint fk_group_purchase_category 
       foreign key (category_id) 
       references category (id);

    alter table group_purchase 
       add constraint fk_group_purchase_seller 
       foreign key (seller_id) 
       references member (id);

    alter table group_purchase_image 
       add constraint fk_group_purchase_image_group_purchase 
       foreign key (group_purchase_id) 
       references group_purchase (id);

    alter table member_category 
       add constraint fk_member_category_category 
       foreign key (category_id) 
       references category (id);

    alter table member_category 
       add constraint fk_member_category_member 
       foreign key (member_id) 
       references member (id);

    alter table notification 
       add constraint fk_notification_group_purchase 
       foreign key (group_purchase_id) 
       references group_purchase (id);

    alter table notification 
       add constraint fk_notification_member 
       foreign key (member_id) 
       references member (id);

    alter table notification 
       add constraint fk_notification_outbox 
       foreign key (outbox_id) 
       references notification_outbox (id);

    alter table notification_outbox 
       add constraint fk_notification_outbox_group_purchase 
       foreign key (group_purchase_id) 
       references group_purchase (id);

    alter table participation 
       add constraint fk_participation_group_purchase 
       foreign key (group_purchase_id) 
       references group_purchase (id);

    alter table participation 
       add constraint fk_participation_member 
       foreign key (member_id) 
       references member (id);
